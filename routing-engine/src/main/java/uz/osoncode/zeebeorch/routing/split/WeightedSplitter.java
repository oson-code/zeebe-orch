package uz.osoncode.zeebeorch.routing.split;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import uz.osoncode.zeebeorch.routing.enums.TargetRole;
import uz.osoncode.zeebeorch.routing.model.RouteTarget;

/**
 * Splits traffic by weight so that a key always reaches the same pool.
 *
 * <p>The buckets are laid out over the configured weights, whether or not the pools are available. When the chosen
 * pool is unavailable, a second, independent hash picks among the available ones in proportion to their weights. Only
 * keys of the unavailable pool move, and they return when it recovers.
 */
public final class WeightedSplitter {

    private static final long FIRST_CHOICE = 0;
    private static final long REDISTRIBUTION = 1;

    // canaries come first, so raising a canary's weight keeps every key it already had
    private static final Comparator<RouteTarget> LAYOUT =
            Comparator.comparing((RouteTarget target) -> target.role() == TargetRole.CANARY ? 0 : 1).thenComparing(RouteTarget::poolId);

    private WeightedSplitter() {
    }

    /**
     * @param poolId        the chosen pool.
     * @param redistributed whether the first choice was unavailable.
     */
    public record Choice(UUID poolId, boolean redistributed) {
    }

    /**
     * @param targets   all targets of a route; only primaries and canaries count.
     * @param stickyKey the key to keep on one pool.
     * @param available whether a pool can take work now.
     * @return the choice, or empty when no pool with a weight is available.
     */
    public static Optional<Choice> choose(List<RouteTarget> targets, long stickyKey, Predicate<UUID> available) {
        List<RouteTarget> layout = targets.stream().filter(target -> target.role().weighted() && target.weightBp() > 0).sorted(LAYOUT).toList();
        if (layout.isEmpty()) {
            return Optional.empty();
        }
        RouteTarget first = pick(layout, BucketHasher.bucket(stickyKey, FIRST_CHOICE));
        if (available.test(first.poolId())) {
            return Optional.of(new Choice(first.poolId(), false));
        }
        List<RouteTarget> healthy = layout.stream().filter(target -> available.test(target.poolId())).toList();
        if (healthy.isEmpty()) {
            return Optional.empty();
        }
        int total = healthy.stream().mapToInt(RouteTarget::weightBp).sum();
        int point = (int) Long.remainderUnsigned(BucketHasher.hash(stickyKey, REDISTRIBUTION), total);
        return Optional.of(new Choice(pick(healthy, point).poolId(), true));
    }

    private static RouteTarget pick(List<RouteTarget> layout, int point) {
        int upper = 0;
        for (RouteTarget target : layout) {
            upper += target.weightBp();
            if (point < upper) {
                return target;
            }
        }
        throw new IllegalStateException("point lies outside the weights");
    }
}
