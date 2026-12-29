"""RabbitMQ."""

import functools
from collections.abc import Mapping
from typing import Any

import pika
import pika.exceptions

from ._base import RETRY_SECONDS, Channel, MessageHandler, Reader, Slots

_IDLE_SECONDS = 0.5


class RabbitMqBroker:
    """The address is amqp://user:password@host:port/vhost. Options are set on the connection parameters of pika."""

    def __init__(self, uri: str, options: Mapping[str, Any]) -> None:
        self._parameters = pika.URLParameters(uri)
        self._parameters.socket_timeout = 5
        for name, value in options.items():
            setattr(self._parameters, name, value)

    def subscribe(self, channel: Channel, consumer_id: str, concurrency: int, handler: MessageHandler) -> Reader:
        return _RabbitMqReader(channel, Slots(handler, concurrency), self._parameters, concurrency).start()

    def close(self) -> None:
        """Each subscription owns its connection."""


class _RabbitMqReader(Reader):
    """pika allows only one thread on a connection, so confirmations are handed to the reading one."""

    def __init__(self, channel: Channel, slots: Slots, parameters: Any, concurrency: int) -> None:
        super().__init__(channel, slots)
        self._parameters = parameters
        self._concurrency = concurrency

    def read(self) -> None:
        connection = pika.BlockingConnection(self._parameters)
        try:
            channel = connection.channel()
            channel.basic_qos(prefetch_count=self._concurrency)
            while not self.stopping:
                self._read_one(connection, channel)
            channel.cancel()
            while not self.slots.idle:
                connection.process_data_events(_IDLE_SECONDS / 5)
            connection.process_data_events(0)
        finally:
            if connection.is_open:
                connection.close()

    def _read_one(self, connection: Any, channel: Any) -> None:
        if not self.slots.acquire(_IDLE_SECONDS):
            # what waits here goes back, because another worker may have time for it
            channel.cancel()
            while not self.stopping and not self.slots.any_free:
                connection.process_data_events(_IDLE_SECONDS / 5)
            return
        delivery, _, body = next(channel.consume(self.channel.destination, inactivity_timeout=_IDLE_SECONDS), (None, None, None))
        if delivery is None or body is None:
            self.slots.release()
            return
        tag = delivery.delivery_tag
        requeue = functools.partial(connection.call_later, RETRY_SECONDS, functools.partial(channel.basic_nack, tag))
        self.slots.run(
            body,
            lambda: connection.add_callback_threadsafe(functools.partial(channel.basic_ack, tag)),
            functools.partial(_ignore_closed, functools.partial(connection.add_callback_threadsafe, requeue)),
        )


def _ignore_closed(call: Any) -> None:
    try:
        call()
    except pika.exceptions.AMQPError:
        # a closed connection gives its messages back by itself
        return
