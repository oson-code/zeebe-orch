"""Apache Kafka."""

import logging
import threading
import time
from collections import deque
from collections.abc import Mapping
from typing import Any

import confluent_kafka

from ._base import RETRY_SECONDS, Channel, MessageHandler, Reader, Slots

_log = logging.getLogger(__name__)
_POLL_SECONDS = 0.1


class KafkaBroker:
    """The address is host:port, or several with commas. Options go to the consumer unchanged, such as security.protocol."""

    def __init__(self, uri: str, options: Mapping[str, Any]) -> None:
        self._settings = {**options, "bootstrap.servers": uri}

    def subscribe(self, channel: Channel, consumer_id: str, concurrency: int, handler: MessageHandler) -> Reader:
        return _KafkaReader(channel, Slots(handler, concurrency), {**self._settings, "client.id": consumer_id}).start()

    def close(self) -> None:
        """Each subscription owns its connection."""


class PartitionProgress:
    """
    Which records of a partition are done. Kafka stores only a position, so it may not pass a record that nobody confirmed.
    """

    def __init__(self) -> None:
        self._open: set[int] = set()
        self._next = 0
        self._moved = False
        self._lock = threading.Lock()

    def started(self, offset: int) -> None:
        with self._lock:
            self._open.add(offset)
            self._next = max(self._next, offset + 1)

    def confirmed(self, offset: int) -> None:
        with self._lock:
            self._open.discard(offset)
            self._moved = True

    def take_position(self) -> int | None:
        """Returns the position to store, or None when nothing changed."""
        with self._lock:
            if not self._moved:
                return None
            self._moved = False
            return min(self._open, default=self._next)


class _KafkaReader(Reader):
    def __init__(self, channel: Channel, slots: Slots, settings: Mapping[str, Any]) -> None:
        super().__init__(channel, slots)
        own = {"group.id": channel.group, "enable.auto.commit": False, "auto.offset.reset": "earliest"}
        self._settings = {**settings, **own}
        self._waiting: deque[Any] = deque()
        self._retries: deque[tuple[float, Any]] = deque()
        self._progress: dict[int, PartitionProgress] = {}

    def read(self) -> None:
        consumer = confluent_kafka.Consumer(self._settings)
        try:
            consumer.subscribe([self.channel.destination], on_revoke=self._revoked, on_lost=self._lost)
            while not self.stopping:
                self._read_once(consumer)
            # keeps polling while handlers run, or Kafka would take this member for dead
            while not self.slots.idle:
                self._poll(consumer, wanted=False)
                self._commit(consumer)
            self._commit(consumer)
        finally:
            self._waiting.clear()
            self._retries.clear()
            self._progress.clear()
            consumer.close()

    def _read_once(self, consumer: Any) -> None:
        self._poll(consumer, wanted=not self._waiting and self.slots.any_free)
        while self._retries and self._retries[0][0] <= time.monotonic():
            self._waiting.appendleft(self._retries.popleft()[1])
        while self._waiting and self.slots.acquire():
            self._start(self._waiting.popleft())
        self._commit(consumer)

    def _poll(self, consumer: Any, *, wanted: bool) -> None:
        (consumer.resume if wanted else consumer.pause)(consumer.assignment())
        record = consumer.poll(_POLL_SECONDS)
        if record is None:
            return
        if record.error():
            raise confluent_kafka.KafkaException(record.error())
        self._progress.setdefault(record.partition(), PartitionProgress()).started(record.offset())
        self._waiting.append(record)

    def _start(self, record: Any) -> None:
        progress = self._progress.get(record.partition())
        if progress is None:
            # the partition moved to another member, which gets the record
            self.slots.release()
            return
        self.slots.run(
            record.value() or b"",
            lambda: progress.confirmed(record.offset()),
            lambda: self._retries.append((time.monotonic() + RETRY_SECONDS, record)),
        )

    def _commit(self, consumer: Any) -> None:
        positions = {partition: progress.take_position() for partition, progress in list(self._progress.items())}
        offsets = [
            confluent_kafka.TopicPartition(self.channel.destination, partition, position)
            for partition, position in positions.items()
            if position is not None
        ]
        if offsets:
            try:
                consumer.commit(offsets=offsets, asynchronous=False)
            except confluent_kafka.KafkaException as e:
                # the records come again, and their jobs refuse the second claim
                _log.warning("storing the position in Kafka failed: topic=%s, reason=%s", self.channel.destination, e)

    def _revoked(self, consumer: Any, partitions: list[Any]) -> None:
        self._commit(consumer)
        self._lost(consumer, partitions)

    def _lost(self, _: Any, partitions: list[Any]) -> None:
        gone = {partition.partition for partition in partitions}
        for partition in gone:
            self._progress.pop(partition, None)
        self._waiting = deque(record for record in self._waiting if record.partition() not in gone)
        self._retries = deque(retry for retry in self._retries if retry[1].partition() not in gone)
