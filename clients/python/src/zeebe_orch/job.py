"""A job, as a handler sees it."""

import threading
import uuid
from collections.abc import Callable, Mapping
from typing import Any, TypeVar

from ._calls import LeaseCalls
from ._patience import patiently
from .camunda import CamundaApi
from .enums import EffectStatus
from .envelope import JobDetails, JobEnvelope
from .exceptions import StepInDoubtError, StepNotDoneError

T = TypeVar("T")


class Job:
    """One job."""

    def __init__(self, envelope: JobEnvelope, calls: LeaseCalls, camunda: CamundaApi) -> None:
        self.envelope = envelope
        self.camunda = camunda
        """Camunda's API, with the rights of this worker."""
        self._calls = calls
        self._pointless = threading.Event()

    @property
    def type(self) -> str:
        return self.envelope.job_type

    @property
    def key(self) -> int:
        return self.envelope.job_key

    @property
    def attempt(self) -> int:
        """1 for the first run of the job."""
        return self.envelope.attempt

    @property
    def idempotency_key(self) -> str:
        """The same for every run of the job. Pass it to payment providers and other outside systems."""
        return self.envelope.idempotency_key

    @property
    def headers(self) -> Mapping[str, str]:
        """The custom headers of the BPMN element."""
        return self.envelope.headers

    @property
    def variables(self) -> Mapping[str, Any]:
        return self.envelope.variables

    @property
    def details(self) -> JobDetails:
        """The process, the element and everything else that Zeebe says about the job."""
        return self.envelope.job

    @property
    def cancelled(self) -> bool:
        """
        Whether the work has become pointless, because the process was cancelled or someone else has the job.

        Python cannot interrupt a handler, so long work should look at this from time to time. An answer is not sent any more.
        """
        return self._pointless.is_set()

    def wait_cancelled(self, seconds: float) -> bool:
        """Sleeps, but no longer than the job matters. Returns whether it became pointless."""
        return self._pointless.wait(seconds)

    def once(self, name: str, step: Callable[[], T]) -> T:
        """
        Runs a step at most once, however often the job runs. Later runs get the result of the first one, which has to be
        something that JSON can hold.

        When the step raises StepNotDoneError, it certainly had no effect and may run again. After any other error, and when the
        program dies in the middle of it, nobody knows. The next run then stops here and the job is held for a person.
        """
        # one token for all repetitions of this call, so that a lost answer doesn't look like an earlier run
        token = str(uuid.uuid4())
        begun = patiently("begin step", self._worthwhile, lambda: self._calls.begin_step(name, token))
        status = EffectStatus(begun["status"])
        if status is EffectStatus.IN_DOUBT:
            raise StepInDoubtError(name)
        if status is EffectStatus.ALREADY_DONE:
            earlier: T = begun["result"]
            return earlier
        return self._run(name, step)

    def change(self, *, retries: int | None = None, priority: int | None = None) -> None:
        """Changes the job in Zeebe while it runs."""
        self._calls.change({name: value for name, value in {"retries": retries, "priority": priority}.items() if value is not None})

    def _run(self, name: str, step: Callable[[], T]) -> T:
        try:
            result = step()
        except StepNotDoneError:
            patiently("release step", self._worthwhile, lambda: self._calls.release_step(name))
            raise
        patiently("finish step", self._worthwhile, lambda: self._calls.finish_step(name, result))
        return result

    def _worthwhile(self) -> bool:
        return not self.cancelled

    def _mark_pointless(self) -> None:
        self._pointless.set()
