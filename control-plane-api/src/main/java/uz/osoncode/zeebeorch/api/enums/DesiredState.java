package uz.osoncode.zeebeorch.api.enums;

/** What the orchestrator wants a worker to do. */
public enum DesiredState {
    /** Take jobs. */
    RUNNING,
    /** Stop taking jobs, finish the current ones, then leave. */
    DRAINING,
    /** Stop. Answers are no longer accepted. */
    STOPPED
}
