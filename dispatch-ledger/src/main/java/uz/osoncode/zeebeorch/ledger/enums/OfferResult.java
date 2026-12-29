package uz.osoncode.zeebeorch.ledger.enums;

/** What the ledger did with a job Zeebe offered. */
public enum OfferResult {
    /** A new run was stored and will be published. */
    DISPATCHED,
    /** The job already has a live run. It now uses the new Zeebe lease, and no worker is told. */
    ATTACHED,
    /** The job was already answered. The stored answer is sent to Zeebe again. */
    ANSWER_REDELIVERED,
    /** The route changed since the decision. Decide again. */
    ROUTE_CHANGED,
    /** Too many runs in a row were never claimed. */
    QUARANTINED
}
