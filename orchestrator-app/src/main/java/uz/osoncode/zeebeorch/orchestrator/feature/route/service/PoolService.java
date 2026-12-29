package uz.osoncode.zeebeorch.orchestrator.feature.route.service;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.audit.api.AuditApi;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.CanaryWatch;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.Guardrail;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolState;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteApi;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteSettings;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RoutingState;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.PoolView;
import uz.osoncode.zeebeorch.orchestrator.feature.route.entity.RouteEntity;
import uz.osoncode.zeebeorch.orchestrator.feature.route.mapper.RouteMapper;
import uz.osoncode.zeebeorch.orchestrator.feature.route.repository.GuardrailRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.route.repository.PoolRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.route.repository.RouteRepository;
import uz.osoncode.zeebeorch.routing.enums.ConflictCode;
import uz.osoncode.zeebeorch.routing.enums.TargetRole;
import uz.osoncode.zeebeorch.routing.match.RouteAmbiguity;
import uz.osoncode.zeebeorch.routing.model.Route;
import uz.osoncode.zeebeorch.routing.model.RouteKey;
import uz.osoncode.zeebeorch.routing.model.RouteTarget;

/** Pools, and the routes that workers create by registering. */
@Service
@RequiredArgsConstructor
public class PoolService implements RouteApi {

    private final RoutingStateService states;
    private final RouteRepository routes;
    private final PoolRepository pools;
    private final GuardrailRepository guardrails;
    private final RouteMapper mapper;
    private final AuditApi audit;

    @Override
    public RoutingState current() {
        return states.current();
    }

    @Override
    public RoutingState refresh() {
        return states.refresh();
    }

    @Override
    public void lock(RouteKey key) {
        routes.lock(key);
    }

    @Override
    public List<String> requiredCapabilities(RouteKey key, Map<String, String> headerMatchers) {
        return routes.findByKey(key, Route.matcherKey(headerMatchers)).map(route -> route.settings().requiredCapabilities()).orElse(List.of());
    }

    @Override
    public UUID ensurePool(PoolRequest request) {
        if (pools.usedByOthers(request)) {
            throw new OrchestratorException(ErrorCode.DENY_GRANT, MessageFormat.format("channel {0} is used by another tenant or environment", request.destination()));
        }
        return pools.ensure(request);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void attachPool(Caller caller, RouteKey key, Map<String, String> headerMatchers, UUID poolId, ConflictCode decision) {
        RouteEntity route = routes.findByKey(key, Route.matcherKey(headerMatchers)).orElseGet(() -> createRoute(caller, key, headerMatchers));
        List<RouteTarget> targets = routes.findTargets().getOrDefault(route.id(), List.of());
        boolean attached = targets.stream().anyMatch(target -> target.poolId().equals(poolId) && target.role() != TargetRole.SHADOW);
        if (attached) {
            routes.raiseVersionsOfPool(poolId);
            return;
        }
        List<RouteTarget> changed = decision == ConflictCode.SPLIT_BY_WEIGHT ? withCanary(targets, poolId) : withNewMain(targets, poolId);
        routes.replaceTargets(route.id(), changed, caller.name());
        audit.record(caller, "POOL_ATTACHED", "ROUTE", route.id().toString(), Map.of("poolId", poolId, "decision", decision));
    }

    @Override
    public void poolChanged(UUID poolId) {
        routes.raiseVersionsOfPool(poolId);
    }

    @Override
    @Transactional
    public void setDesiredState(UUID poolId, DesiredState state) {
        if (!pools.setDesiredState(poolId, state)) {
            throw OrchestratorException.notFound("pool");
        }
        routes.raiseVersionsOfPool(poolId);
    }

    @Override
    @Transactional
    public void giveTraffic(Caller caller, UUID routeId, UUID poolId, int weightBp, String reason) {
        routes.findById(routeId).orElseThrow(() -> OrchestratorException.notFound("route"));
        List<RouteTarget> targets = routes.findTargets().getOrDefault(routeId, List.of());
        routes.replaceTargets(routeId, Weights.give(targets, poolId, weightBp), caller.name());
        audit.record(caller, "TRAFFIC_CHANGED", "ROUTE", routeId.toString(), Map.of("poolId", poolId, "weightBp", weightBp, "reason", reason));
    }

    @Override
    @Transactional
    public UUID deploy(Caller caller, PoolRequest request, int weightBp) {
        routes.lock(request.key());
        UUID poolId = ensurePool(request);
        attachPool(caller, request.key(), Map.of(), poolId, ConflictCode.SPLIT_BY_WEIGHT);
        setDesiredState(poolId, DesiredState.RUNNING);
        UUID routeId = routes.findByKey(request.key(), "").orElseThrow().id();
        List<RouteTarget> weighted = routes.findTargets().get(routeId).stream().filter(target -> target.role().weighted()).toList();
        if (weighted.size() > 1) {
            giveTraffic(caller, routeId, poolId, weightBp, "deployed");
        }
        audit.record(caller, "VERSION_DEPLOYED", "POOL", poolId.toString(), Map.of("jobType", request.key().jobType(), "weightBp", weightBp));
        return poolId;
    }

    @Override
    public List<CanaryWatch> canaries() {
        Map<UUID, Guardrail> rules = guardrails.findAll();
        Map<UUID, List<RouteTarget>> targets = routes.findTargets();
        Map<UUID, PoolState> known = states.current().pools();
        return routes.findAll().stream().filter(route -> rules.containsKey(route.id()) && rules.get(route.id()).enabled())
                .flatMap(route -> targets.getOrDefault(route.id(), List.of()).stream()
                        .filter(target -> target.role() == TargetRole.CANARY && target.weightBp() > 0 && known.containsKey(target.poolId()))
                        .map(target -> new CanaryWatch(route.id(), known.get(target.poolId()), route.updatedAt(), rules.get(route.id()))))
                .toList();
    }

    public List<PoolView> list(Caller caller) {
        caller.requireAnywhere(Role.VIEWER);
        return pools.findAll().stream().filter(pool -> caller.may(Role.VIEWER, pool.key().environment(), pool.key().tenantId(), pool.key().jobType())).map(mapper::toView).toList();
    }

    @Transactional
    public void changeDesiredState(Caller caller, UUID poolId, DesiredState state) {
        PoolState pool = pools.findAll().stream().filter(found -> found.id().equals(poolId)).findFirst().orElseThrow(() -> OrchestratorException.notFound("pool"));
        caller.require(Role.OPERATOR, pool.key().environment(), pool.key().tenantId(), pool.key().jobType());
        setDesiredState(poolId, state);
        audit.record(caller, MessageFormat.format("POOL_{0}", state), "POOL", poolId.toString(), Map.of("jobType", pool.key().jobType()));
    }

    private RouteEntity createRoute(Caller caller, RouteKey key, Map<String, String> headerMatchers) {
        Route wanted = new Route(UUID.randomUUID(), key, headerMatchers, false, List.of(), 1);
        List<Route> existing = routes.findAll().stream().map(route -> mapper.toRoute(route, List.of())).toList();
        RouteAmbiguity.findTie(wanted, existing).ifPresent(tie -> {
            throw new OrchestratorException(ErrorCode.ROUTE_CONFLICT, MessageFormat.format("a job could match both these headers and those of route {0}", tie.id()));
        });
        UUID id = routes.insert(key, headerMatchers, RouteSettings.DEFAULTS, caller.name());
        return routes.findById(id).orElseThrow();
    }

    /** A canary starts with no traffic. A person or a deployment gives it some. With nothing to compare it to, a pool is the main one. */
    private static List<RouteTarget> withCanary(List<RouteTarget> targets, UUID poolId) {
        List<RouteTarget> changed = new ArrayList<>(targets.stream().filter(target -> !target.poolId().equals(poolId)).toList());
        boolean first = changed.stream().noneMatch(target -> target.role().weighted());
        changed.add(first ? new RouteTarget(poolId, TargetRole.PRIMARY, RouteTarget.FULL_WEIGHT) : new RouteTarget(poolId, TargetRole.CANARY, 0));
        return changed;
    }

    /** Reached only when no other pool of the route has a living worker, so it takes over all traffic. */
    private static List<RouteTarget> withNewMain(List<RouteTarget> targets, UUID poolId) {
        List<RouteTarget> changed = new ArrayList<>(targets.stream().filter(target -> !target.role().weighted() && !target.poolId().equals(poolId)).toList());
        changed.add(new RouteTarget(poolId, TargetRole.PRIMARY, RouteTarget.FULL_WEIGHT));
        return changed;
    }
}
