package uz.osoncode.zeebeorch.orchestrator.feature.worker.enums;

/** Why a worker is drained. */
public enum DrainReason {
    /** A person asked for it. */
    REQUESTED,
    /** The worker said goodbye. */
    LEFT,
    /** Its heartbeats stopped. */
    LOST
}
