package uz.osoncode.zeebeorch.orchestrator.feature.route.service;

import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.audit.api.AuditApi;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.Guardrail;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteSettings;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.CreateOverrideRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.CreateRouteRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.OverrideView;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.RouteView;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.TargetDto;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.UpdateRouteRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.route.entity.RouteEntity;
import uz.osoncode.zeebeorch.orchestrator.feature.route.mapper.RouteMapper;
import uz.osoncode.zeebeorch.orchestrator.feature.route.repository.GuardrailRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.route.repository.OverrideRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.route.repository.PoolRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.route.repository.RouteRepository;
import uz.osoncode.zeebeorch.routing.match.RouteAmbiguity;
import uz.osoncode.zeebeorch.routing.model.Route;
import uz.osoncode.zeebeorch.routing.model.RouteKey;
import uz.osoncode.zeebeorch.routing.model.RouteTarget;

/** What people do with routes. */
@Service
@RequiredArgsConstructor
public class RouteService {

    private final RouteRepository routes;
    private final PoolRepository pools;
    private final OverrideRepository overrides;
    private final GuardrailRepository guardrails;
    private final RouteMapper mapper;
    private final AuditApi audit;

    public List<RouteView> list(Caller caller) {
        caller.requireAnywhere(Role.VIEWER);
        Map<UUID, List<RouteTarget>> targets = routes.findTargets();
        Map<UUID, Guardrail> rules = guardrails.findAll();
        return routes.findAll().stream().filter(route -> may(caller, Role.VIEWER, route.key()))
                .map(route -> mapper.toView(route, targets.getOrDefault(route.id(), List.of()), rules.get(route.id()))).toList();
    }

    @Transactional
    public UUID create(Caller caller, CreateRouteRequest request) {
        RouteKey key = new RouteKey(request.environment(), request.tenantId(), request.jobType());
        require(caller, key);
        routes.lock(key);
        List<RouteTarget> targets = targets(key, request.targets());
        checkTies(new Route(UUID.randomUUID(), key, request.headerMatchers(), request.settings().allowFallback(), targets, 1));
        UUID id = routes.insert(key, request.headerMatchers(), request.settings(), caller.name());
        routes.replaceTargets(id, targets, caller.name());
        audit.record(caller, "ROUTE_CREATED", "ROUTE", id.toString(), detail(request.settings(), targets));
        return id;
    }

    @Transactional
    public void update(Caller caller, UUID id, UpdateRouteRequest request) {
        RouteEntity route = find(caller, id);
        if (route.version() != request.version()) {
            throw OrchestratorException.conflict("the route changed since you read it");
        }
        List<RouteTarget> targets = targets(route.key(), request.targets());
        mapper.toRoute(route, targets);
        routes.update(id, request.settings(), caller.name());
        routes.replaceTargets(id, targets, caller.name());
        audit.record(caller, "ROUTE_CHANGED", "ROUTE", id.toString(), detail(request.settings(), targets));
    }

    @Transactional
    public void delete(Caller caller, UUID id) {
        find(caller, id);
        routes.delete(id);
        audit.record(caller, "ROUTE_DELETED", "ROUTE", id.toString(), Map.of());
    }

    @Transactional
    public void saveGuardrail(Caller caller, UUID id, Guardrail guardrail) {
        find(caller, id);
        guardrails.save(id, guardrail);
        audit.record(caller, "GUARDRAIL_CHANGED", "ROUTE", id.toString(), Map.of("enabled", guardrail.enabled()));
    }

    public List<OverrideView> overrides(Caller caller) {
        caller.requireAnywhere(Role.VIEWER);
        return overrides.findLive().stream().filter(view -> caller.may(Role.VIEWER, view.environment(), view.tenantId(), view.jobType())).toList();
    }

    @Transactional
    public UUID createOverride(Caller caller, CreateOverrideRequest request) {
        RouteKey key = new RouteKey(request.environment(), request.tenantId(), request.jobType());
        require(caller, key);
        requirePool(key, request.poolId());
        UUID id = overrides.insert(request, caller.name());
        audit.record(caller, "OVERRIDE_CREATED", "OVERRIDE", id.toString(), Map.of("poolId", request.poolId(), "reason", request.reason(), "expiresAt", request.expiresAt().toString()));
        return id;
    }

    @Transactional
    public void deleteOverride(Caller caller, UUID id) {
        OverrideView view = overrides.findLive().stream().filter(found -> found.id().equals(id)).findFirst().orElseThrow(() -> OrchestratorException.notFound("override"));
        caller.require(Role.OPERATOR, view.environment(), view.tenantId(), view.jobType());
        overrides.delete(id);
        audit.record(caller, "OVERRIDE_DELETED", "OVERRIDE", id.toString(), Map.of());
    }

    private RouteEntity find(Caller caller, UUID id) {
        RouteEntity route = routes.findById(id).orElseThrow(() -> OrchestratorException.notFound("route"));
        require(caller, route.key());
        return route;
    }

    private List<RouteTarget> targets(RouteKey key, List<TargetDto> wanted) {
        wanted.forEach(target -> requirePool(key, target.poolId()));
        return wanted.stream().map(mapper::toTarget).toList();
    }

    private void requirePool(RouteKey key, UUID poolId) {
        if (pools.findAll().stream().noneMatch(pool -> pool.id().equals(poolId) && pool.key().equals(key))) {
            throw OrchestratorException.invalid(MessageFormat.format("pool {0} does not serve this job type", poolId));
        }
    }

    private void checkTies(Route route) {
        List<Route> existing = routes.findAll().stream().map(found -> mapper.toRoute(found, List.of())).toList();
        RouteAmbiguity.findTie(route, existing).ifPresent(tie -> {
            throw new OrchestratorException(ErrorCode.ROUTE_CONFLICT, MessageFormat.format("a job could match both these headers and those of route {0}", tie.id()));
        });
    }

    private static Map<String, Object> detail(RouteSettings settings, List<RouteTarget> targets) {
        return Map.of("settings", settings, "targets", targets);
    }

    private static void require(Caller caller, RouteKey key) {
        caller.require(Role.OPERATOR, key.environment(), key.tenantId(), key.jobType());
    }

    private static boolean may(Caller caller, Role role, RouteKey key) {
        return caller.may(role, key.environment(), key.tenantId(), key.jobType());
    }
}
