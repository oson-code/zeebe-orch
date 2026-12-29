package uz.osoncode.zeebeorch.routing.enums;

/** Why the router chose a pool, or none. */
public enum DecisionReason {
    /** A live override pinned the job. */
    OVERRIDE,
    /** The weighted split chose the pool. */
    WEIGHTED,
    /** The pool the split chose is unavailable, so its traffic moved to a healthy one. */
    REDISTRIBUTED,
    /** No weighted pool is available, and the route allows its fallback. */
    FALLBACK,
    /** No route exists for the job. */
    NO_ROUTE,
    /** A route exists, but none of its pools can take work. */
    NO_TARGET
}
