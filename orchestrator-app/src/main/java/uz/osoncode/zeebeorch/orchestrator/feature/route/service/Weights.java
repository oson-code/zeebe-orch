package uz.osoncode.zeebeorch.orchestrator.feature.route.service;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import uz.osoncode.zeebeorch.routing.enums.TargetRole;
import uz.osoncode.zeebeorch.routing.exception.InvalidRouteException;
import uz.osoncode.zeebeorch.routing.model.RouteTarget;

/** Moves traffic between the pools of a route. The weights always total 10000. */
final class Weights {

    private Weights() {
    }

    /**
     * Gives one pool a share and splits the rest among the others in proportion to what they had.
     *
     * @throws InvalidRouteException when the pool is not part of the split, or nobody is left to take the rest.
     */
    static List<RouteTarget> give(List<RouteTarget> targets, UUID poolId, int weightBp) {
        RouteTarget chosen = targets.stream().filter(target -> target.poolId().equals(poolId) && target.role().weighted()).findFirst()
                .orElseThrow(() -> new InvalidRouteException(MessageFormat.format("pool {0} gets no share of this route", poolId)));
        List<RouteTarget> others = targets.stream().filter(target -> target.role().weighted() && target != chosen).toList();
        int rest = RouteTarget.FULL_WEIGHT - weightBp;
        if (others.isEmpty() && rest > 0) {
            throw new InvalidRouteException("no other pool can take the rest of the traffic");
        }
        List<RouteTarget> changed = new ArrayList<>(targets.stream().filter(target -> !target.role().weighted()).toList());
        changed.add(new RouteTarget(poolId, weightBp == RouteTarget.FULL_WEIGHT ? TargetRole.PRIMARY : chosen.role(), weightBp));
        changed.addAll(share(others, rest));
        return changed;
    }

    private static List<RouteTarget> share(List<RouteTarget> targets, int total) {
        int before = targets.stream().mapToInt(RouteTarget::weightBp).sum();
        List<RouteTarget> shared = new ArrayList<>();
        int left = total;
        for (RouteTarget target : targets) {
            int weight = before == 0 ? 0 : (int) ((long) total * target.weightBp() / before);
            shared.add(new RouteTarget(target.poolId(), target.role(), weight));
            left -= weight;
        }
        if (left > 0) {
            // rounding, or a share for pools that had none: the biggest takes it
            RouteTarget biggest = shared.stream().max(Comparator.comparingInt(RouteTarget::weightBp).thenComparing(target -> target.role() == TargetRole.PRIMARY)).orElseThrow();
            shared.set(shared.indexOf(biggest), new RouteTarget(biggest.poolId(), biggest.role(), biggest.weightBp() + left));
        }
        return shared;
    }
}
