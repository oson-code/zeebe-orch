"""Turns broker messages into jobs."""

import logging
import uuid
from collections.abc import Callable
from dataclasses import dataclass

from ._calls import Lease, LeaseCalls
from ._http import Http
from ._job_run import Handler, JobRun
from ._tracing import Tracing
from .camunda import CamundaApi
from .enums import DeliveryMode
from .envelope import JobEnvelope
from .exceptions import EnvelopeFormatError
from .job import Job

_log = logging.getLogger(__name__)


@dataclass(frozen=True, slots=True)
class MessageReceiver:
    """Handles the messages of one worker."""

    worker_id: str
    handler: Handler
    shadow_handler: Handler
    http: Http
    camunda: CamundaApi
    tracing: Tracing

    def handle(self, body: bytes, confirm: Callable[[], None]) -> None:
        """confirm: tells the broker to forget the message. Without it, the message comes again."""
        try:
            envelope = JobEnvelope.decode(body)
        except EnvelopeFormatError:
            # it would fail again every time. The orchestrator sends the job anew, because nobody claims it
            _log.exception("dropping a message that is not a job")
            confirm()
            return
        with self.tracing.job(envelope):
            self._run(envelope, confirm)

    def _run(self, envelope: JobEnvelope, confirm: Callable[[], None]) -> None:
        lease = Lease(self.worker_id, str(uuid.uuid4()), envelope.lease_token or "", envelope.fencing_epoch)
        calls = LeaseCalls(self.http, envelope.dispatch_id, lease)
        job = Job(envelope, calls, self.camunda)
        if envelope.mode is DeliveryMode.SHADOW:
            confirm()
            self._run_copy(job)
        else:
            JobRun(job, calls, self.handler).run(confirm)

    def _run_copy(self, job: Job) -> None:
        try:
            self.shadow_handler(job)
        except Exception:
            _log.warning("a handler failed on a copy of a job: jobType=%s, jobKey=%s", job.type, job.key, exc_info=True)
