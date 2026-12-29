"""A running worker."""

import logging
import threading
from collections.abc import Callable, Mapping
from typing import Any, Self

from ._calls import WorkerCalls
from .brokers import Channel, Subscription
from .enums import DesiredState, ErrorCode, WorkerState
from .exceptions import RefusedError, UnreachableError

_log = logging.getLogger(__name__)
_LOST = "LOST"
_RETRY_SECONDS = 5.0


class Worker:
    """Close it to finish the current jobs and leave."""

    def __init__(
        self, worker_id: str, request: Mapping[str, Any], calls: WorkerCalls, subscribe: Callable[[Channel], Subscription]
    ) -> None:
        self.id = worker_id
        """The orchestrator lists the worker under this."""
        self._request = request
        self._calls = calls
        self._subscribe_to = subscribe
        self._state = WorkerState.CONNECTING
        self._registered: Mapping[str, Any] | None = None
        self._subscriptions: dict[Channel, Subscription] = {}
        self._lock = threading.RLock()
        self._gone = threading.Event()

    @property
    def state(self) -> WorkerState:
        return self._state

    def open(self) -> None:
        """
        Registers and starts. An unreachable orchestrator is waited for in the background.

        Raises RefusedError when the orchestrator does not accept the worker.
        """
        try:
            self._register()
        except UnreachableError as e:
            _log.warning("the orchestrator cannot be reached, will keep trying: worker=%s, reason=%s", self.id, e)
        threading.Thread(target=self._keep_alive, name="zeebe-orch-worker", daemon=True).start()

    def close(self) -> None:
        """Takes no more jobs, waits for the current ones and tells the orchestrator."""
        if self._change_state(set(WorkerState) - {WorkerState.STOPPED}, WorkerState.STOPPED):
            self._tell_leaving()
            # heartbeats go on meanwhile, so that running jobs are not taken for lost
            self._unsubscribe()
            _log.info("worker stopped: worker=%s", self.id)
        self._gone.set()

    def __enter__(self) -> Self:
        return self

    def __exit__(self, *_: object) -> None:
        self.close()

    def _tell_leaving(self) -> None:
        try:
            self._calls.leave(self.id)
        except (UnreachableError, RefusedError) as e:
            _log.warning("could not tell the orchestrator that a worker leaves: worker=%s, reason=%s", self.id, e)

    def _register(self) -> None:
        registered = self._calls.register(self._request)
        with self._lock:
            closed = self._state is WorkerState.STOPPED
            if not closed:
                self._registered = registered
                self._subscribe(registered)
        if closed:
            # in the meantime
            self._tell_leaving()
            return
        self._change_state({WorkerState.CONNECTING}, WorkerState.RUNNING)
        _log.info("worker registered: worker=%s, channels=%s", self.id, [channel["destination"] for channel in registered["subscriptions"]])

    def _subscribe(self, registered: Mapping[str, Any]) -> None:
        """Pools may have moved to another channel since the last registration."""
        wanted = {Channel(item["transport"], item["destination"], item["consumerGroup"]) for item in registered["subscriptions"]}
        with self._lock:
            old = [self._subscriptions.pop(channel) for channel in set(self._subscriptions) - wanted]
            for channel in wanted - set(self._subscriptions):
                self._subscriptions[channel] = self._subscribe_to(channel)
        for subscription in old:
            subscription.close()

    def _unsubscribe(self) -> None:
        with self._lock:
            current = list(self._subscriptions.values())
            self._subscriptions.clear()
        # outside of the lock: this waits for running jobs
        for subscription in current:
            subscription.stop()
        for subscription in current:
            subscription.close()

    def _keep_alive(self) -> None:
        while not self._gone.wait(self._pause()):
            self._beat()

    def _pause(self) -> float:
        registered = self._registered
        return _RETRY_SECONDS if registered is None else float(registered["heartbeatIntervalSeconds"])

    def _beat(self) -> None:
        registered = self._registered
        try:
            if registered is None:
                self._register()
            else:
                self._follow(self._calls.heartbeat(self.id, registered["ownerEpoch"]))
        except UnreachableError as e:
            _log.warning("a worker heartbeat got no answer: worker=%s, reason=%s", self.id, e)
        except RefusedError as e:
            _log.warning("a worker call was refused: worker=%s, code=%s, reason=%s", self.id, e.code, e)
            if e.code == ErrorCode.FENCE_REJECT:
                self._reconnect()
        except Exception:
            # such as a broker that is down
            _log.exception("a worker could not follow the orchestrator, will try again: worker=%s", self.id)

    def _follow(self, wish: Mapping[str, Any]) -> None:
        steps = {DesiredState.RUNNING: self._resume, DesiredState.DRAINING: self._drain, DesiredState.STOPPED: self._stop}
        steps[DesiredState(wish["desiredState"])](wish.get("drainReason"))

    def _resume(self, _: str | None) -> None:
        registered = self._registered
        if registered is not None and self._change_state({WorkerState.DRAINING}, WorkerState.RUNNING):
            self._subscribe(registered)

    def _drain(self, reason: str | None) -> None:
        if self._change_state({WorkerState.RUNNING}, WorkerState.DRAINING):
            _log.info("the orchestrator wants no more jobs done here: worker=%s, reason=%s", self.id, reason)
            # waits for running jobs, and heartbeats must go on
            threading.Thread(target=self._unsubscribe, name="zeebe-orch-drain", daemon=True).start()

    def _stop(self, reason: str | None) -> None:
        """A worker that only was out of touch comes back by itself. One that a person stopped does not."""
        if reason == _LOST:
            self._reconnect()
        elif self._change_state(set(WorkerState) - {WorkerState.STOPPED}, WorkerState.STOPPED):
            _log.info("the orchestrator stopped the worker: worker=%s, reason=%s", self.id, reason)
            self._unsubscribe()

    def _reconnect(self) -> None:
        if self._change_state(set(WorkerState) - {WorkerState.STOPPED}, WorkerState.CONNECTING):
            self._registered = None

    def _change_state(self, before: set[WorkerState], after: WorkerState) -> bool:
        with self._lock:
            if self._state not in before:
                return False
            self._state = after
            return True
