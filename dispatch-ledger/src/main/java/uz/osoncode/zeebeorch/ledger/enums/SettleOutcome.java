package uz.osoncode.zeebeorch.ledger.enums;

/** How Zeebe reacted to a command. */
public enum SettleOutcome {
    /** Accepted. */
    ACCEPTED,
    /** The job no longer exists. */
    JOB_GONE,
    /** The job is not ours to settle at the moment: offered again, in an incident, or not active. */
    NOT_ACTIVATED,
    /** Zeebe will never accept the command, for example because a variable is malformed. */
    REJECTED,
    /** Zeebe could not be reached or was overloaded. */
    UNAVAILABLE
}
