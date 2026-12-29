"""Joins the trace of a job. With the extra "otel" there is a span for each job; without it, calls still name the trace."""

import contextlib
from collections.abc import Iterator, MutableMapping
from contextvars import ContextVar
from typing import Protocol

from .envelope import JobEnvelope


class Tracing(Protocol):
    """How traces are carried on."""

    def job(self, envelope: JobEnvelope) -> contextlib.AbstractContextManager[None]:
        """Everything inside belongs to the trace of the job."""
        ...

    def add_to(self, headers: MutableMapping[str, str]) -> None:
        """Adds the current trace to the headers of a call."""
        ...


def _carrier(envelope: JobEnvelope) -> dict[str, str]:
    pairs = {"traceparent": envelope.traceparent, "tracestate": envelope.tracestate}
    return {name: value for name, value in pairs.items() if value is not None}


class PassedOnTracing:
    """Repeats what the orchestrator sent."""

    _current: ContextVar[dict[str, str] | None] = ContextVar("zeebe_orch_trace", default=None)

    @contextlib.contextmanager
    def job(self, envelope: JobEnvelope) -> Iterator[None]:
        token = self._current.set(_carrier(envelope))
        try:
            yield
        finally:
            self._current.reset(token)

    def add_to(self, headers: MutableMapping[str, str]) -> None:
        headers.update(self._current.get() or {})


def find_tracing() -> Tracing:
    """Chooses by what is installed."""
    try:
        from ._otel import OpenTelemetryTracing  # noqa: PLC0415
    except ImportError:
        return PassedOnTracing()
    return OpenTelemetryTracing()
