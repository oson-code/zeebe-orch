package uz.osoncode.zeebeorch.orchestrator.feature.route.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import uz.osoncode.zeebeorch.routing.model.Route;
import uz.osoncode.zeebeorch.routing.model.RoutingSnapshot;

/**
 * Everything a routing decision needs, read at one moment.
 *
 * @param snapshot routes and overrides.
 * @param settings settings by route.
 * @param pools    pools by id.
 */
public record RoutingState(RoutingSnapshot snapshot, List<Route> routes, Map<UUID, RouteSettings> settings, Map<UUID, PoolState> pools) {

    public static final RoutingState EMPTY = new RoutingState(RoutingSnapshot.EMPTY, List.of(), Map.of(), Map.of());

    public boolean available(UUID poolId) {
        PoolState pool = pools.get(poolId);
        return pool != null && pool.available();
    }
}
