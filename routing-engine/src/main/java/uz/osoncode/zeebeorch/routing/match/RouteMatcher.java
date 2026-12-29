package uz.osoncode.zeebeorch.routing.match;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import uz.osoncode.zeebeorch.routing.enums.DecisionReason;
import uz.osoncode.zeebeorch.routing.enums.TargetRole;
import uz.osoncode.zeebeorch.routing.model.JobFacts;
import uz.osoncode.zeebeorch.routing.model.Route;
import uz.osoncode.zeebeorch.routing.model.RouteOverride;
import uz.osoncode.zeebeorch.routing.model.RouteTarget;
import uz.osoncode.zeebeorch.routing.model.RoutingDecision;
import uz.osoncode.zeebeorch.routing.model.RoutingSnapshot;
import uz.osoncode.zeebeorch.routing.split.WeightedSplitter;

/**
 * Decides where a job goes. A pure function: the same input always gives the same answer.
 *
 * <p>Order: live override, then the route with the most header matches, then its weighted pools, then its fallback.
 */
public final class RouteMatcher {

    // the id settles what the ambiguity check should already have prevented, so the answer never depends on list order
    private static final Comparator<Route> MOST_SPECIFIC =
            Comparator.comparingInt((Route route) -> route.headerMatchers().size()).reversed().thenComparing(Route::id);
    // a pin of one instance beats a pin of the whole job type; among equals the one that lives longest wins
    private static final Comparator<RouteOverride> NARROWEST = Comparator
            .comparing((RouteOverride override) -> override.processInstanceKey() == null)
            .thenComparing(RouteOverride::expiresAt, Comparator.reverseOrder())
            .thenComparing(RouteOverride::id);

    private RouteMatcher() {
    }

    /**
     * @param snapshot  all routes and overrides.
     * @param job       the job.
     * @param available whether a pool can take work now. Draining pools must answer false.
     * @param now       the current time, for override expiry.
     * @return the decision; never null.
     */
    public static RoutingDecision decide(RoutingSnapshot snapshot, JobFacts job, Predicate<UUID> available, Instant now) {
        Route route = snapshot.routes(job.key()).stream().filter(candidate -> candidate.matches(job)).min(MOST_SPECIFIC).orElse(null);
        if (route == null) {
            return RoutingDecision.none(null, DecisionReason.NO_ROUTE);
        }
        Optional<RouteOverride> pin = snapshot.overrides(job.key()).stream().filter(override -> override.appliesTo(job, now)).min(NARROWEST);
        if (pin.isPresent() && available.test(pin.get().poolId())) {
            return new RoutingDecision(route, pin.get().poolId(), DecisionReason.OVERRIDE, shadows(route, available));
        }
        if (pin.isPresent() && pin.get().strict()) {
            return RoutingDecision.none(route, DecisionReason.NO_TARGET);
        }
        return WeightedSplitter.choose(route.targets(), job.stickyKey(), available)
                .map(choice -> new RoutingDecision(route, choice.poolId(),
                        choice.redistributed() ? DecisionReason.REDISTRIBUTED : DecisionReason.WEIGHTED, shadows(route, available)))
                .or(() -> fallback(route, available))
                .orElseGet(() -> RoutingDecision.none(route, DecisionReason.NO_TARGET));
    }

    private static Optional<RoutingDecision> fallback(Route route, Predicate<UUID> available) {
        if (!route.allowFallback()) {
            return Optional.empty();
        }
        return pools(route, TargetRole.FALLBACK, available).stream().findFirst()
                .map(poolId -> new RoutingDecision(route, poolId, DecisionReason.FALLBACK, shadows(route, available)));
    }

    private static List<UUID> shadows(Route route, Predicate<UUID> available) {
        return pools(route, TargetRole.SHADOW, available);
    }

    private static List<UUID> pools(Route route, TargetRole role, Predicate<UUID> available) {
        return route.targets().stream().filter(target -> target.role() == role).map(RouteTarget::poolId).filter(available).sorted().toList();
    }
}
