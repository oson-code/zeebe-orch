"""What can go wrong, and what a handler can raise."""

from collections.abc import Mapping
from typing import Any


class ZeebeOrchError(Exception):
    """Every error of this library."""


class RefusedError(ZeebeOrchError):
    """The orchestrator, or Camunda behind it, said no. Repeating the call would not help."""

    def __init__(self, status: int, code: str | None, message: str) -> None:
        super().__init__(message)
        self.status = status
        self.code = code


class UnreachableError(ZeebeOrchError):
    """There was no answer. Nobody knows whether the call had an effect."""


class EnvelopeFormatError(ZeebeOrchError):
    """A message is not a job."""


class MissingBrokerError(ZeebeOrchError):
    """The orchestrator sends jobs through a broker that this program has no address or library for."""


class StepInDoubtError(ZeebeOrchError):
    """An earlier run started this step and never said how it ended. The job is held for a person."""

    def __init__(self, name: str) -> None:
        super().__init__(f"nobody knows whether the step '{name}' happened")


class BpmnError(ZeebeOrchError):
    """Raise it from a handler for a business error that the process handles, such as a declined card."""

    def __init__(self, code: str, message: str = "", variables: Mapping[str, Any] | None = None) -> None:
        super().__init__(message)
        self.code = code
        self.variables = variables


class StepNotDoneError(ZeebeOrchError):
    """Raise it from a step that certainly had no effect, so that the next run may try it again."""


class OutcomeUnknownError(ZeebeOrchError):
    """Raise it from a handler when nobody knows whether the work happened. A person then decides, and nothing runs twice."""
