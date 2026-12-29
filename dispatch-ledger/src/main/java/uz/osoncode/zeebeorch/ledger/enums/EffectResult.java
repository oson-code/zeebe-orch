package uz.osoncode.zeebeorch.ledger.enums;

/** The answer to starting a run-once step. */
public enum EffectResult {
    /** Not done yet. Do it now. */
    PROCEED,
    /** Done in an earlier run. Use the stored result. */
    ALREADY_DONE,
    /** An earlier run started it and never finished. The job is now held. */
    IN_DOUBT,
    /** The caller does not hold the lease. */
    STALE
}
