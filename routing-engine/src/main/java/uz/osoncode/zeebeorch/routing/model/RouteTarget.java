package uz.osoncode.zeebeorch.routing.model;

import java.text.MessageFormat;
import java.util.UUID;
import uz.osoncode.zeebeorch.routing.enums.TargetRole;
import uz.osoncode.zeebeorch.routing.exception.InvalidRouteException;

/**
 * A pool in a route.
 *
 * @param poolId   the pool.
 * @param role     what the pool does in the route.
 * @param weightBp share of the traffic in basis points, 0 to 10000.
 */
public record RouteTarget(UUID poolId, TargetRole role, int weightBp) {

    /** The whole traffic, in basis points. */
    public static final int FULL_WEIGHT = 10_000;

    /**
     * @throws InvalidRouteException when the weight is out of range or the role has no weight.
     */
    public RouteTarget {
        if (weightBp < 0 || weightBp > FULL_WEIGHT) {
            throw new InvalidRouteException(MessageFormat.format("weight {0,number,#} is outside 0..10000", weightBp));
        }
        if (!role.weighted() && weightBp != 0) {
            throw new InvalidRouteException(MessageFormat.format("a {0} target takes no weight", role));
        }
    }
}
