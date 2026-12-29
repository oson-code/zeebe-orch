"""Takes one job from claim to answer."""

import contextvars
import logging
import threading
from collections.abc import Callable
from datetime import UTC, datetime

from . import answers
from ._calls import LeaseCalls
from ._patience import patiently
from .answers import Answer
from .enums import ErrorCode
from .exceptions import BpmnError, OutcomeUnknownError, RefusedError, StepInDoubtError, UnreachableError
from .job import Job

Handler = Callable[[Job], Answer | None]

_log = logging.getLogger(__name__)
_NOT_OURS = {ErrorCode.ALREADY_CLAIMED, ErrorCode.STALE_LEASE, ErrorCode.NOT_FOUND, ErrorCode.ALREADY_SETTLED}
"""Refusals after which the message is useless: someone else has the job, or it is over."""


class JobRun:
    """One run."""

    def __init__(self, job: Job, calls: LeaseCalls, handler: Handler) -> None:
        self._job = job
        self._calls = calls
        self._handler = handler
        self._over = threading.Event()

    def run(self, confirm: Callable[[], None]) -> None:
        """confirm: tells the broker to forget the message."""
        claimed = self._claim()
        # from here on the lease protects the job, not the broker
        self._forget(confirm)
        if claimed:
            self._work()

    def _claim(self) -> bool:
        claim_by = self._job.envelope.lease.claim_by
        try:
            return not patiently("claim", lambda: datetime.now(UTC) < claim_by, self._calls.heartbeat)
        except RefusedError as e:
            if e.code not in _NOT_OURS:
                raise
            _log.debug("skipping a message: jobType=%s, dispatch=%s, reason=%s", self._job.type, self._job.envelope.dispatch_id, e.code)
            return False

    def _forget(self, confirm: Callable[[], None]) -> None:
        try:
            confirm()
        except Exception as e:
            # it comes again and is then refused, because the job is claimed
            _log.warning("could not confirm a message to the broker: dispatch=%s, reason=%r", self._job.envelope.dispatch_id, e)

    def _work(self) -> None:
        # heartbeats go on until the answer has arrived, however long that takes
        context = contextvars.copy_context()
        threading.Thread(target=context.run, args=(self._keep_lease,), name="zeebe-orch-lease", daemon=True).start()
        try:
            answer = self._handle()
            if answer is not None:
                self._send(answer)
        finally:
            self._over.set()

    def _handle(self) -> Answer | None:
        """Returns the answer, or None when nobody waits for one."""
        try:
            return self._result()
        except StepInDoubtError as e:
            _log.warning("the job is held for a person: jobKey=%s, reason=%s", self._job.key, e)
            return None
        except OutcomeUnknownError as e:
            _log.warning("nobody knows what happened to the job: jobKey=%s, reason=%s", self._job.key, e)
            return answers._abandon(str(e))
        except Exception as e:
            _log.warning("a handler failed: jobType=%s, jobKey=%s", self._job.type, self._job.key, exc_info=True)
            return answers.fail(f"{type(e).__name__}: {e}")

    def _result(self) -> Answer:
        try:
            return _checked(self._handler(self._job))
        except BpmnError as e:
            return answers.error(e.code, str(e), e.variables)

    def _send(self, answer: Answer) -> None:
        if self._job.cancelled:
            _log.info("the job was cancelled or given to someone else, so its answer is not sent: jobKey=%s", self._job.key)
            return
        try:
            self._deliver(answer)
        except RefusedError as e:
            _log.warning("an answer was refused: jobKey=%s, code=%s, reason=%s", self._job.key, e.code, e)
            if e.code == ErrorCode.ANSWER_NOT_ALLOWED:
                # without this the job would wait until its lease ends, and nobody would know why
                self._deliver(answers.fail(str(e), retries=0))
            elif e.code not in _NOT_OURS:
                self._deliver(answers._abandon(f"the work is done, but its answer was refused: {e}"))

    def _deliver(self, answer: Answer) -> None:
        patiently("answer", lambda: not self._job.cancelled, lambda: self._calls.answer(answer))

    def _keep_lease(self) -> None:
        while not self._over.wait(self._job.envelope.lease.heartbeat_seconds) and not self._job.cancelled:
            self._extend_lease()

    def _extend_lease(self) -> None:
        try:
            if self._calls.heartbeat():
                self._stop_work("the process was cancelled")
        except UnreachableError as e:
            # the orchestrator gives everybody their full time again after an outage
            _log.warning("a lease heartbeat got no answer: jobKey=%s, reason=%s", self._job.key, e)
        except RefusedError as e:
            if e.code in _NOT_OURS:
                self._stop_work(str(e))
            else:
                _log.warning("a lease heartbeat was refused: jobKey=%s, reason=%s", self._job.key, e)

    def _stop_work(self, reason: str) -> None:
        if not self._over.is_set():
            _log.warning("the work on a job has become pointless: jobKey=%s, reason=%s", self._job.key, reason)
            self._job._mark_pointless()


def _checked(result: Answer | None) -> Answer:
    if result is None:
        return answers.complete()
    if not isinstance(result, Answer):
        # the work is done, so the job must not simply run again
        raise OutcomeUnknownError(f"the handler returned {type(result).__name__}; return complete(...), fail(...) or nothing")
    return result
