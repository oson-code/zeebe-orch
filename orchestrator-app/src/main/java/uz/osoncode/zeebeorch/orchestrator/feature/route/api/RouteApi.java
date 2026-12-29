package uz.osoncode.zeebeorch.orchestrator.feature.route.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.routing.enums.ConflictCode;
import uz.osoncode.zeebeorch.routing.model.RouteKey;

/** What other features may do with routes and pools. */
public interface RouteApi {

    /** @return the state read last, at most about a second old. */
    RoutingState current();

    /** Reads the state again. */
    RoutingState refresh();

    /** Makes changes to one job type wait for each other until the transaction ends. */
    void lock(RouteKey key);

    /** @return capabilities a worker needs for the route with these header matchers. */
    List<String> requiredCapabilities(RouteKey key, Map<String, String> headerMatchers);

    /** Finds the pool on this channel, or creates it. */
    UUID ensurePool(PoolRequest request);

    /**
     * Puts a pool on a route after its registration was accepted, and creates the route when missing.
     *
     * @param decision ACCEPT makes it the main pool, SPLIT_BY_WEIGHT adds it with no traffic, MERGE_POOL changes nothing.
     */
    void attachPool(Caller caller, RouteKey key, Map<String, String> headerMatchers, UUID poolId, ConflictCode decision);

    /** Voids decisions that were made before the pool changed. */
    void poolChanged(UUID poolId);

    /** Changes what a pool should do. */
    void setDesiredState(UUID poolId, DesiredState state);

    /** Gives a pool a share of the traffic and scales the other pools to the rest. */
    void giveTraffic(Caller caller, UUID routeId, UUID poolId, int weightBp, String reason);

    /**
     * Creates the pool of a managed version, puts it on the general route and gives it a share of the traffic.
     *
     * @return the pool.
     */
    UUID deploy(Caller caller, PoolRequest request, int weightBp);

    /** @return canaries with traffic whose route has an enabled guardrail. */
    List<CanaryWatch> canaries();
}
