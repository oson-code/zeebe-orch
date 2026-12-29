"""Redis Streams."""

import threading
import time
from collections.abc import Mapping
from typing import Any

import redis

from ._base import Channel, MessageHandler, Reader, Slots

_BLOCK_MS = 1000
_TAKEOVER_SECONDS = 5.0


class RedisBroker:
    """
    Options: redelivery-ms is how long a message may stay unconfirmed before another worker gets it. All others go to
    redis.Redis.from_url.
    """

    def __init__(self, uri: str, options: Mapping[str, Any]) -> None:
        more = dict(options)
        self._redelivery_ms = int(more.pop("redelivery-ms", 30_000))
        # the answers of protocol 3 have another form
        defaults = {"socket_connect_timeout": 5, "socket_timeout": 10, "socket_keepalive": True, "protocol": 2}
        self._client = redis.Redis.from_url(uri, **{**defaults, **more, "decode_responses": False})

    def subscribe(self, channel: Channel, consumer_id: str, concurrency: int, handler: MessageHandler) -> Reader:
        return _RedisReader(channel, Slots(handler, concurrency), self._client, consumer_id, self._redelivery_ms).start()

    def close(self) -> None:
        self._client.close()


class _RedisReader(Reader):
    def __init__(self, channel: Channel, slots: Slots, client: Any, consumer_id: str, redelivery_ms: int) -> None:
        super().__init__(channel, slots)
        self._client = client
        self._consumer_id = consumer_id
        self._redelivery_ms = redelivery_ms
        self._running: set[bytes] = set()
        self._lock = threading.Lock()
        self._next_takeover = 0.0

    def read(self) -> None:
        while not self.stopping:
            if self.slots.acquire(_BLOCK_MS / 1000):
                self._read_one()
        self._wait_idle()

    def _read_one(self) -> None:
        used = False
        try:
            entry = self._abandoned() or self._new()
            if entry is not None and self._remember(entry[0]):
                used = True
                self._start(*entry)
        finally:
            if not used:
                self.slots.release()

    def _abandoned(self) -> tuple[bytes, Mapping[bytes, bytes]] | None:
        """A message that another worker took and never confirmed."""
        if time.monotonic() < self._next_takeover:
            return None
        found = self._client.xautoclaim(
            self.channel.destination, self.channel.group, self._consumer_id, self._redelivery_ms, "0-0", count=1
        )[1]
        # entries that were deleted meanwhile have no content
        entries = [entry for entry in found if entry[1]]
        if entries:
            first: tuple[bytes, Mapping[bytes, bytes]] = entries[0]
            return first
        self._next_takeover = time.monotonic() + min(_TAKEOVER_SECONDS, self._redelivery_ms / 1000)
        return None

    def _new(self) -> tuple[bytes, Mapping[bytes, bytes]] | None:
        found = self._client.xreadgroup(self.channel.group, self._consumer_id, {self.channel.destination: ">"}, count=1, block=_BLOCK_MS)
        entry: tuple[bytes, Mapping[bytes, bytes]] | None = found[0][1][0] if found else None
        return entry

    def _start(self, entry_id: bytes, fields: Mapping[bytes, bytes]) -> None:
        self.slots.run(fields.get(b"body", b""), lambda: self._confirm(entry_id), lambda: self._forget(entry_id))

    def _confirm(self, entry_id: bytes) -> None:
        self._client.xack(self.channel.destination, self.channel.group, entry_id)
        self._client.xdel(self.channel.destination, entry_id)
        self._forget(entry_id)

    def _remember(self, entry_id: bytes) -> bool:
        with self._lock:
            new = entry_id not in self._running
            self._running.add(entry_id)
            return new

    def _forget(self, entry_id: bytes) -> None:
        with self._lock:
            self._running.discard(entry_id)
