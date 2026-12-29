"""Traces with OpenTelemetry. Only imported when it is installed."""

import contextlib
from collections.abc import Iterator, MutableMapping

from opentelemetry import trace
from opentelemetry.trace.propagation.tracecontext import TraceContextTextMapPropagator

from ._tracing import _carrier
from .envelope import JobEnvelope


class OpenTelemetryTracing:
    """A span for each job, inside the trace of the orchestrator."""

    def __init__(self) -> None:
        self._propagator = TraceContextTextMapPropagator()

    @contextlib.contextmanager
    def job(self, envelope: JobEnvelope) -> Iterator[None]:
        parent = self._propagator.extract(_carrier(envelope))
        attributes: dict[str, str | int] = {"zeebe.job_key": envelope.job_key, "zeebe_orch.dispatch_id": envelope.dispatch_id}
        tracer = trace.get_tracer("zeebe_orch")
        with tracer.start_as_current_span(f"run {envelope.job_type}", parent, trace.SpanKind.CONSUMER, attributes):
            yield

    def add_to(self, headers: MutableMapping[str, str]) -> None:
        self._propagator.inject(headers)
