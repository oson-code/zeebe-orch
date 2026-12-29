package uz.osoncode.zeebeorch.orchestrator.feature.gateway.enums;

/** The state of a command sent with an Idempotency-Key. */
public enum IdempotencyState {
    /** Sent. Without an answer the outcome is unknown. */
    STARTED,
    /** Answered. The answer is repeated for the same key. */
    DONE
}
