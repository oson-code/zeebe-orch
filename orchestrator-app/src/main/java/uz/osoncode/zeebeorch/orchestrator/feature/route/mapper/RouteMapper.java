package uz.osoncode.zeebeorch.orchestrator.feature.route.mapper;

import java.util.List;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.Guardrail;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolState;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.OverrideView;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.PoolView;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.RouteView;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.TargetDto;
import uz.osoncode.zeebeorch.orchestrator.feature.route.entity.RouteEntity;
import uz.osoncode.zeebeorch.routing.model.Route;
import uz.osoncode.zeebeorch.routing.model.RouteKey;
import uz.osoncode.zeebeorch.routing.model.RouteOverride;
import uz.osoncode.zeebeorch.routing.model.RouteTarget;

/** Turns routes into what the API shows and what the engine needs. */
@Component
public class RouteMapper {

    public RouteView toView(RouteEntity route, List<RouteTarget> targets, Guardrail guardrail) {
        return new RouteView(route.id(), route.key().environment(), route.key().tenantId(), route.key().jobType(), route.headerMatchers(), route.settings(),
                targets.stream().map(target -> new TargetDto(target.poolId(), target.role(), target.weightBp())).toList(), guardrail, route.version(), route.updatedBy(), route.updatedAt());
    }

    public PoolView toView(PoolState pool) {
        return new PoolView(pool.id(), pool.key().environment(), pool.key().tenantId(), pool.key().jobType(), pool.kind(), pool.managedVersionId(), pool.versionNumber(), pool.transport(), pool.destination(),
                pool.consumerGroup(), pool.desiredState(), pool.available(), pool.workers());
    }

    public Route toRoute(RouteEntity route, List<RouteTarget> targets) {
        return new Route(route.id(), route.key(), route.headerMatchers(), route.settings().allowFallback(), targets, route.version());
    }

    public RouteTarget toTarget(TargetDto target) {
        return new RouteTarget(target.poolId(), target.role(), target.weightBp());
    }

    public RouteOverride toOverride(OverrideView view) {
        return new RouteOverride(view.id(), new RouteKey(view.environment(), view.tenantId(), view.jobType()), view.processInstanceKey() == null ? null : Long.valueOf(view.processInstanceKey()),
                view.poolId(), view.strict(), view.expiresAt());
    }
}
