"""What a handler can answer."""

from collections.abc import Iterable, Mapping
from dataclasses import dataclass, field
from datetime import datetime
from typing import Any

from . import _json
from .exceptions import OutcomeUnknownError


@dataclass(frozen=True, slots=True)
class Answer:
    """The result of a job. Make one with the functions of this module."""

    action: str
    content: Mapping[str, Any] = field(repr=False)

    def __post_init__(self) -> None:
        # a mistake shows in the handler. The work is done by then, so the job must not simply run again
        try:
            _json.encode(self.content)
        except (TypeError, ValueError) as e:
            raise OutcomeUnknownError(f"the answer cannot be sent as JSON: {e}") from e


def complete(variables: Mapping[str, Any] | None = None, *, business_id: str | None = None) -> Answer:
    """The work is done. The variables go to the process."""
    return _completion(variables=variables or {}, businessId=business_id)


def fail(
    message: str, *, retries: int | None = None, backoff_seconds: float | None = None, variables: Mapping[str, Any] | None = None
) -> Answer:
    """
    The work failed and may be tried again.

    retries: how many tries are left. Without it, one less than before. 0 makes an incident.
    """
    backoff = None if backoff_seconds is None else round(backoff_seconds * 1000)
    return Answer("fail", {"failure": _present(errorMessage=message, retries=retries, retryBackoffMs=backoff, variables=variables)})


def error(code: str, message: str = "", variables: Mapping[str, Any] | None = None) -> Answer:
    """A business error that the process handles. Raising BpmnError does the same."""
    return Answer("bpmn-error", {"error": _present(errorCode=code, errorMessage=message, variables=variables)})


def deny(reason: str) -> Answer:
    """For user task listeners: refuses what the user did."""
    return _completion(taskResult={"denied": True, "deniedReason": reason})


def correct(
    *,
    assignee: str | None = None,
    due_date: datetime | None = None,
    follow_up_date: datetime | None = None,
    candidate_users: Iterable[str] | None = None,
    candidate_groups: Iterable[str] | None = None,
    priority: int | None = None,
) -> Answer:
    """For user task listeners: accepts what the user did and changes the task. Empty values clear a field."""
    corrections = _present(
        assignee=assignee,
        dueDate=due_date,
        followUpDate=follow_up_date,
        candidateUsers=None if candidate_users is None else list(candidate_users),
        candidateGroups=None if candidate_groups is None else list(candidate_groups),
        priority=priority,
    )
    return _completion(taskResult={"corrections": corrections})


def activate(elements: Mapping[str, Mapping[str, Any]], *, fulfilled: bool = False, cancel_others: bool = False) -> Answer:
    """
    For ad-hoc sub-processes: what to do next.

    elements: the ids of the elements to start, each with its variables.
    fulfilled: whether the sub-process is finished.
    cancel_others: whether to stop what still runs in it.
    """
    chosen = [{"elementId": element, "variables": variables} for element, variables in elements.items()]
    return _completion(
        adHocResult={"activateElements": chosen, "completionConditionFulfilled": fulfilled, "cancelRemainingInstances": cancel_others}
    )


def _abandon(reason: str) -> Answer:
    return Answer("abandon", {"reason": reason})


def _completion(**content: Any) -> Answer:
    return Answer("complete", {"result": _present(**content)})


def _present(**content: Any) -> dict[str, Any]:
    return {name: value for name, value in content.items() if value is not None}
