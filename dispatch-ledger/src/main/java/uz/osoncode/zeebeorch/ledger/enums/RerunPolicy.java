package uz.osoncode.zeebeorch.ledger.enums;

/** What to do with a job whose worker was lost after starting it. */
public enum RerunPolicy {
    /** Hold it for a person. The default. */
    HOLD,
    /** Run it again: the job type is marked safe to repeat. */
    RERUN
}
