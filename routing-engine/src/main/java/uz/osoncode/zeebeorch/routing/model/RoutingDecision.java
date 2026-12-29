package uz.osoncode.zeebeorch.routing.model;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import uz.osoncode.zeebeorch.routing.enums.DecisionReason;

/**
 * Where a job goes, and why.
 *
 * @param route   the route used, or null without one.
 * @param poolId  the chosen pool, or null when none can take the job.
 * @param reason  why.
 * @param shadows pools that get a copy.
 */
public record RoutingDecision(Route route, UUID poolId, DecisionReason reason, List<UUID> shadows) {

    public RoutingDecision {
        shadows = List.copyOf(shadows);
    }

    public static RoutingDecision none(Route route, DecisionReason reason) {
        return new RoutingDecision(route, null, reason, List.of());
    }

    public Optional<UUID> pool() {
        return Optional.ofNullable(poolId);
    }
}
