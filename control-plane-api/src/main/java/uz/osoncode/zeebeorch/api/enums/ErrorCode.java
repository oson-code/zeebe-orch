package uz.osoncode.zeebeorch.api.enums;

/** Why a call was refused. Stable: clients may depend on these. */
public enum ErrorCode {
    /** Something else already serves the job type. */
    ROUTE_CONFLICT,
    /** The worker id belongs to someone else, or was evicted. */
    FENCE_REJECT,
    /** The caller has no grant for this. */
    DENY_GRANT,
    /** The worker lacks something the job type needs. */
    DENY_CAPABILITY,
    /** The run is over, was replaced or belongs to another worker. Stop working on it. */
    STALE_LEASE,
    /** Another worker claimed the job first. Skip the message. */
    ALREADY_CLAIMED,
    /** Send a lease heartbeat before answering. */
    NOT_CLAIMED,
    /** A different answer was stored before. */
    ALREADY_SETTLED,
    /** This kind of job does not take this answer. */
    ANSWER_NOT_ALLOWED,
    /** The request is malformed. */
    INVALID_REQUEST,
    /** No such thing. */
    NOT_FOUND,
    /** Someone else changed it first. Read it again. */
    CONFLICT,
    /** A call with the same Idempotency-Key is running, or its outcome is unknown. */
    OUTCOME_UNKNOWN,
    /** Sign in first. */
    UNAUTHENTICATED,
    /** Camunda or a broker cannot be reached. */
    UPSTREAM_UNAVAILABLE,
    /** A fault of the orchestrator. */
    INTERNAL
}
