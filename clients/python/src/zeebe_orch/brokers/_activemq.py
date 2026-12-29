"""ActiveMQ Classic, through STOMP."""

import queue
import threading
from collections.abc import Mapping
from typing import Any
from urllib.parse import unquote, urlsplit

import stomp

from ._base import RETRY_SECONDS, Channel, MessageHandler, Slots, Subscription
from ._base import Reader as _Reader

_DEFAULT_PORT = 61613
_WAIT_SECONDS = 0.5
_HEARTBEAT_MS = 10_000
_ID = "jobs"


class ActiveMqBroker:
    """The address is stomp://user:password@host:61613. Options go to stomp.Connection."""

    def __init__(self, uri: str, options: Mapping[str, Any]) -> None:
        self._address = urlsplit(uri)
        self._options = options

    def subscribe(self, channel: Channel, consumer_id: str, concurrency: int, handler: MessageHandler) -> Subscription:
        # one connection for each job at a time: a shared one would hold messages back that others have time for
        return _Readers([_ActiveMqReader(channel, Slots(handler, 1), self._connect) for _ in range(concurrency)])

    def close(self) -> None:
        """Each subscription owns its connections."""

    def _connect(self, listener: stomp.ConnectionListener) -> Any:
        host = self._address.hostname or "localhost"
        connection = stomp.Connection(
            [(host, self._address.port or _DEFAULT_PORT)],
            **{"heartbeats": (_HEARTBEAT_MS, _HEARTBEAT_MS), "reconnect_attempts_max": 1, "auto_decode": False, **self._options},
        )
        connection.set_listener("jobs", listener)
        connection.connect(unquote(self._address.username or ""), unquote(self._address.password or ""), wait=True)
        return connection


class _Readers:
    def __init__(self, readers: list["_ActiveMqReader"]) -> None:
        self._readers = [reader.start() for reader in readers]

    def stop(self) -> None:
        for reader in self._readers:
            reader.stop()

    def close(self) -> None:
        self.stop()
        for reader in self._readers:
            reader.close()


class _Inbox(stomp.ConnectionListener):  # type: ignore[misc]
    """Hands messages over to the reading thread. None says that the connection broke."""

    def __init__(self) -> None:
        self.frames: queue.SimpleQueue[Any] = queue.SimpleQueue()

    def on_message(self, frame: Any) -> None:
        self.frames.put(frame)

    def on_error(self, _: Any) -> None:
        self.frames.put(None)

    def on_disconnected(self) -> None:
        self.frames.put(None)


class _ActiveMqReader(_Reader):
    def __init__(self, channel: Channel, slots: Slots, connect: Any) -> None:
        super().__init__(channel, slots)
        self._connect = connect

    def read(self) -> None:
        inbox = _Inbox()
        connection = self._connect(inbox)
        try:
            connection.subscribe(f"/queue/{self.channel.destination}", _ID, "client-individual", {"activemq.prefetchSize": 1})
            while not self.stopping:
                self._read_one(connection, inbox)
        finally:
            if connection.is_connected():
                connection.disconnect()

    def _read_one(self, connection: Any, inbox: _Inbox) -> None:
        try:
            frame = inbox.frames.get(timeout=_WAIT_SECONDS)
        except queue.Empty:
            return
        if frame is None:
            raise ConnectionError("the connection to ActiveMQ broke")
        self._handle(connection, frame)

    def _handle(self, connection: Any, frame: Any) -> None:
        wanted = threading.Event()
        again = threading.Event()
        self.slots.acquire()
        body = frame.body if isinstance(frame.body, bytes) else frame.body.encode()
        self.slots.run(body, wanted.set, again.set)
        self._wait_idle()
        if again.is_set():
            # a new connection gets it again. A negative answer would move it to the dead letters
            self._stopping.wait(RETRY_SECONDS)
            raise ConnectionError("a message was not handled")
        # only now, because the broker would send the next one at once and it would wait here. A copy that arrives elsewhere in
        # the meantime does no harm: the job refuses the second claim
        connection.ack(frame.headers.get("ack") or frame.headers["message-id"], _ID)
