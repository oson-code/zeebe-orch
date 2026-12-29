package uz.osoncode.zeebeorch.routing.enums;

/** What a pool does in a route. */
public enum TargetRole {
    /** Normal traffic. */
    PRIMARY,
    /** A new version receiving part of the traffic. */
    CANARY,
    /** Used only when no primary or canary is available and the route allows it. */
    FALLBACK,
    /** Receives copies that are never answered. */
    SHADOW;

    /** @return whether the role takes part in the weighted split. */
    public boolean weighted() {
        return this == PRIMARY || this == CANARY;
    }
}
