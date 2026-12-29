package uz.osoncode.zeebeorch.routing.enums;

/** Who runs the workers of a pool. */
public enum PoolKind {
    /** Workers that registered themselves. */
    SELF_REGISTERED,
    /** Workers written in the UI and run by the orchestrator's runtimes. */
    MANAGED
}
