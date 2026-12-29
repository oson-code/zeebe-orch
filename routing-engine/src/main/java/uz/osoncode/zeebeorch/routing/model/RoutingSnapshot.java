package uz.osoncode.zeebeorch.routing.model;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** An immutable copy of all routes and overrides, so that one decision never sees half of a change. */
public final class RoutingSnapshot {

    /** No routes at all. */
    public static final RoutingSnapshot EMPTY = new RoutingSnapshot(List.of(), List.of());

    private final Map<RouteKey, List<Route>> routes;
    private final Map<RouteKey, List<RouteOverride>> overrides;

    public RoutingSnapshot(Collection<Route> routes, Collection<RouteOverride> overrides) {
        this.routes = Map.copyOf(routes.stream().collect(Collectors.groupingBy(Route::key, Collectors.toUnmodifiableList())));
        this.overrides = Map.copyOf(overrides.stream().collect(Collectors.groupingBy(RouteOverride::key, Collectors.toUnmodifiableList())));
    }

    public List<Route> routes(RouteKey key) {
        return routes.getOrDefault(key, List.of());
    }

    public List<RouteOverride> overrides(RouteKey key) {
        return overrides.getOrDefault(key, List.of());
    }
}
