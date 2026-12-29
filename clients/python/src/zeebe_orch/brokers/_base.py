"""What all brokers have in common."""

import logging
import threading
from abc import ABC, abstractmethod
from collections.abc import Callable
from dataclasses import dataclass
from typing import Protocol

_log = logging.getLogger(__name__)

RETRY_SECONDS = 1.0
"""How long to wait before trying something again."""

MessageHandler = Callable[[bytes, Callable[[], None]], None]
"""Gets the message, and a function that tells the broker to forget it. Without that the message comes again."""


@dataclass(frozen=True, slots=True)
class Channel:
    """Where jobs arrive."""

    transport: str
    destination: str
    group: str


class Subscription(Protocol):
    """Receives from one channel."""

    def stop(self) -> None:
        """Takes no more messages."""
        ...

    def close(self) -> None:
        """Takes no more messages and waits for the running handlers."""
        ...


class Broker(Protocol):
    """A connection to a broker."""

    def subscribe(self, channel: Channel, consumer_id: str, concurrency: int, handler: MessageHandler) -> Subscription: ...

    def close(self) -> None: ...


class Slots:
    """Runs handlers in threads, never more at once than allowed."""

    def __init__(self, handler: MessageHandler, concurrency: int) -> None:
        self._handler = handler
        self._concurrency = concurrency
        self._free = concurrency
        self._changed = threading.Condition()

    def acquire(self, timeout: float = 0) -> bool:
        """Returns whether a slot was taken in time. Follow with run or release."""
        with self._changed:
            if not self._changed.wait_for(lambda: self._free > 0, timeout):
                return False
            self._free -= 1
            return True

    def release(self) -> None:
        """Gives back a slot."""
        with self._changed:
            self._free += 1
            self._changed.notify_all()

    @property
    def any_free(self) -> bool:
        return self._free > 0

    @property
    def idle(self) -> bool:
        return self._free == self._concurrency

    def run(self, body: bytes, confirm: Callable[[], None], redeliver: Callable[[], None]) -> None:
        """
        Handles a message in the slot that was taken.

        redeliver: called afterwards when the handler did not confirm the message.
        """
        threading.Thread(target=self._run, args=(body, confirm, redeliver), name="zeebe-orch-job").start()

    def _run(self, body: bytes, confirm: Callable[[], None], redeliver: Callable[[], None]) -> None:
        confirmed = threading.Event()

        def confirm_once() -> None:
            if not confirmed.is_set():
                confirm()
                confirmed.set()

        try:
            self._handler(body, confirm_once)
        except Exception as e:
            # no stack trace: a worker that cannot reach the orchestrator would fill the log
            _log.warning("handling a message failed: confirmed=%s, reason=%r", confirmed.is_set(), e)
        finally:
            if not confirmed.is_set():
                redeliver()
            self.release()


class Reader(ABC):
    """Reads in a thread of its own, and connects again when something breaks."""

    def __init__(self, channel: Channel, slots: Slots) -> None:
        self.channel = channel
        self.slots = slots
        self._stopping = threading.Event()
        self._thread = threading.Thread(target=self._run, name=f"zeebe-orch-{channel.transport}", daemon=True)

    def start(self) -> "Reader":
        self._thread.start()
        return self

    @property
    def stopping(self) -> bool:
        return self._stopping.is_set()

    def stop(self) -> None:
        self._stopping.set()

    def close(self) -> None:
        self.stop()
        self._thread.join()

    @abstractmethod
    def read(self) -> None:
        """
        Connects and reads until it is stopping. Then it waits until the slots are idle, because running handlers may still
        want to confirm. Any error leads to a new call.
        """

    def _run(self) -> None:
        while not self.stopping or not self.slots.idle:
            try:
                self.read()
            except Exception as e:
                _log.warning(
                    "reading from %s failed, trying again: destination=%s, reason=%r", self.channel.transport, self.channel.destination, e
                )
                self._stopping.wait(RETRY_SECONDS)
                if self.stopping:
                    self._wait_idle()

    def _wait_idle(self) -> None:
        while not self.slots.idle:
            threading.Event().wait(RETRY_SECONDS / 10)
