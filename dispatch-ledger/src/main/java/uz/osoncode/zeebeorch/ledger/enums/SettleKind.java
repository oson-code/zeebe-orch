package uz.osoncode.zeebeorch.ledger.enums;

/** A command owed to Zeebe. */
public enum SettleKind {
    COMPLETE,
    FAIL,
    THROW_ERROR,
    /** Give the job back with its retries unchanged, so Zeebe offers it again. */
    HAND_BACK,
    /** Fail the job with no retries, so it shows as an incident in Operate. */
    RAISE_INCIDENT,
    /** Restore a retry and resolve the incident, so Zeebe offers the job again. */
    REOPEN;

    /** @return whether the command delivers a worker's or operator's answer, which must never be lost. */
    public boolean carriesAnswer() {
        return this == COMPLETE || this == FAIL || this == THROW_ERROR;
    }
}
