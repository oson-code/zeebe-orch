package uz.osoncode.zeebeorch.ledger.enums;

/** What the ledger did with an answer. */
public enum AnswerResult {
    /** Stored. It will reach Zeebe. */
    ACCEPTED,
    /** The same answer was stored before. */
    REPEATED,
    /** A different answer was stored before. */
    ALREADY_SETTLED,
    /** The caller never claimed the run. */
    NOT_CLAIMED,
    /** The run is over, was replaced, or the token is wrong. */
    STALE,
    /** No such run. */
    UNKNOWN
}
