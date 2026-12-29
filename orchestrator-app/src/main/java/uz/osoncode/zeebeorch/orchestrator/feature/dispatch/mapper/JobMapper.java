package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.mapper;

import java.time.Duration;
import java.util.List;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.ledger.model.DispatchPlan;
import uz.osoncode.zeebeorch.ledger.model.LeasePolicy;
import uz.osoncode.zeebeorch.ledger.model.OfferedJob;
import uz.osoncode.zeebeorch.ledger.model.ShadowTarget;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolState;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteSettings;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RoutingState;
import uz.osoncode.zeebeorch.routing.model.JobFacts;
import uz.osoncode.zeebeorch.routing.model.RouteKey;
import uz.osoncode.zeebeorch.routing.model.RoutingDecision;

@Component
public class JobMapper {

    public JobFacts toFacts(OfferedJob job) {
        return new JobFacts(new RouteKey(job.ref().environment(), job.tenantId(), job.jobType()), job.ref().jobKey(), job.details().processInstanceKey(), job.headers());
    }

    public DispatchPlan toPlan(RoutingDecision decision, RoutingState state, String traceparent) {
        PoolState pool = state.pools().get(decision.poolId());
        List<ShadowTarget> shadows = decision.shadows().stream().map(state.pools()::get).map(shadow -> new ShadowTarget(shadow.id(), shadow.transport(), shadow.destination())).toList();
        return new DispatchPlan(decision.route().id(), decision.route().version(), pool.id(), pool.transport(), pool.destination(), shadows,
                toPolicy(state.settings().get(decision.route().id())), traceparent, null);
    }

    private static LeasePolicy toPolicy(RouteSettings settings) {
        return new LeasePolicy(Duration.ofSeconds(settings.leaseTtlSeconds()), Duration.ofSeconds(settings.reconnectGraceSeconds()), Duration.ofSeconds(settings.claimTimeoutSeconds()),
                Duration.ofSeconds(settings.zeebeTimeoutSeconds()), settings.maxDispatchAttempts(), settings.rerunPolicy());
    }
}
