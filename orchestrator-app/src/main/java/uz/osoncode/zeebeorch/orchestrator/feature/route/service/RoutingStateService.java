package uz.osoncode.zeebeorch.orchestrator.feature.route.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolState;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RoutingState;
import uz.osoncode.zeebeorch.orchestrator.feature.route.entity.RouteEntity;
import uz.osoncode.zeebeorch.orchestrator.feature.route.mapper.RouteMapper;
import uz.osoncode.zeebeorch.orchestrator.feature.route.repository.OverrideRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.route.repository.PoolRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.route.repository.RouteRepository;
import uz.osoncode.zeebeorch.routing.model.Route;
import uz.osoncode.zeebeorch.routing.model.RouteTarget;
import uz.osoncode.zeebeorch.routing.model.RoutingSnapshot;

/** Keeps the routing state in memory. Decisions made on an old state are caught by the ledger's version check. */
@Service
@RequiredArgsConstructor
public class RoutingStateService {

    private final RouteRepository routes;
    private final PoolRepository pools;
    private final OverrideRepository overrides;
    private final RouteMapper mapper;
    private volatile RoutingState state = RoutingState.EMPTY;

    public RoutingState current() {
        return state;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RoutingState refresh() {
        List<RouteEntity> stored = routes.findAll();
        Map<UUID, List<RouteTarget>> targets = routes.findTargets();
        List<Route> all = stored.stream().map(route -> mapper.toRoute(route, targets.getOrDefault(route.id(), List.of()))).toList();
        RoutingSnapshot snapshot = new RoutingSnapshot(all, overrides.findLive().stream().map(mapper::toOverride).toList());
        state = new RoutingState(snapshot, all, stored.stream().collect(Collectors.toMap(RouteEntity::id, RouteEntity::settings)),
                pools.findAll().stream().collect(Collectors.toMap(PoolState::id, Function.identity())));
        return state;
    }
}
