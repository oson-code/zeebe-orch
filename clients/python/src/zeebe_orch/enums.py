"""The fixed words of the orchestrator's API."""

from enum import StrEnum


class WorkerState(StrEnum):
    """What a worker is doing."""

    CONNECTING = "CONNECTING"
    RUNNING = "RUNNING"
    DRAINING = "DRAINING"
    STOPPED = "STOPPED"


class DesiredState(StrEnum):
    """What the orchestrator wants a worker to do."""

    RUNNING = "RUNNING"
    DRAINING = "DRAINING"
    STOPPED = "STOPPED"


class DeliveryMode(StrEnum):
    """Real work, or a copy for trying out a new worker."""

    ACTIVE = "ACTIVE"
    SHADOW = "SHADOW"


class EffectStatus(StrEnum):
    """Whether a step may run."""

    PROCEED = "PROCEED"
    ALREADY_DONE = "ALREADY_DONE"
    IN_DOUBT = "IN_DOUBT"


class ErrorCode(StrEnum):
    """Refusals that the client reacts to. There are more, and they arrive as plain text."""

    FENCE_REJECT = "FENCE_REJECT"
    STALE_LEASE = "STALE_LEASE"
    ALREADY_CLAIMED = "ALREADY_CLAIMED"
    ALREADY_SETTLED = "ALREADY_SETTLED"
    ANSWER_NOT_ALLOWED = "ANSWER_NOT_ALLOWED"
    NOT_FOUND = "NOT_FOUND"
