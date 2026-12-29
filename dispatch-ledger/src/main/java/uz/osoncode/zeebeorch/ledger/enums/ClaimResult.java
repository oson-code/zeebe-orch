package uz.osoncode.zeebeorch.ledger.enums;

/** The answer to a claim or heartbeat. */
public enum ClaimResult {
    /** The lease is held. */
    HELD_BY_CALLER,
    /** Another worker holds it. Skip the message. */
    HELD_BY_OTHER,
    /** The run is over, was replaced, or the token is wrong. */
    STALE,
    /** No such run. */
    UNKNOWN
}
