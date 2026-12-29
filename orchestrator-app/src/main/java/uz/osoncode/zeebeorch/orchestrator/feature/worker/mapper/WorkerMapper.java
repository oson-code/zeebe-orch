package uz.osoncode.zeebeorch.orchestrator.feature.worker.mapper;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.api.worker.RegisterRequest;
import uz.osoncode.zeebeorch.api.worker.RegisterResponse;
import uz.osoncode.zeebeorch.api.worker.WorkerHeartbeatResponse;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolState;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.dto.WorkerView;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.entity.WorkerEntity;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.service.PlannedBinding;
import uz.osoncode.zeebeorch.routing.conflict.BindingRequest;
import uz.osoncode.zeebeorch.routing.conflict.Channel;
import uz.osoncode.zeebeorch.routing.enums.ConflictCode;
import uz.osoncode.zeebeorch.routing.enums.WorkerState;

@Component
public class WorkerMapper {

    public WorkerView toView(WorkerEntity worker, long inFlight, List<PoolState> pools) {
        return new WorkerView(worker.id(), worker.owner(), worker.state(), worker.capabilities(), worker.metadata(), worker.registeredAt(), worker.lastHeartbeatAt(), worker.drainDeadline(),
                reason(worker), inFlight, pools.stream().map(WorkerMapper::toServedPool).toList());
    }

    public WorkerHeartbeatResponse toHeartbeat(WorkerEntity worker, long inFlight) {
        return new WorkerHeartbeatResponse(worker.state().name(), desiredState(worker.state()), worker.drainDeadline(), reason(worker), inFlight);
    }

    public DesiredState desiredState(WorkerState state) {
        return switch (state) {
            case REGISTERED, ACTIVE, DEGRADED -> DesiredState.RUNNING;
            case DRAINING -> DesiredState.DRAINING;
            case DRAINED, EVICTED -> DesiredState.STOPPED;
        };
    }

    public BindingRequest toBindingRequest(Caller caller, RegisterRequest request, PlannedBinding planned, boolean capable) {
        return new BindingRequest(request.workerId(), caller.principal(), request.ownerEpoch(), planned.pool().kind(), planned.pool().key(), planned.matcherKey(),
                new Channel(planned.pool().transport(), planned.pool().destination(), planned.pool().consumerGroup()),
                planned.pool().managedVersionId() == null ? null : planned.pool().managedVersionId().toString(), request.canary(), planned.granted(), capable);
    }

    public RegisterResponse.Subscription toSubscription(PlannedBinding planned, UUID poolId, ConflictCode decision) {
        return new RegisterResponse.Subscription(planned.pool().key().jobType(), poolId, planned.pool().transport(), planned.pool().destination(), planned.pool().consumerGroup(), decision.name());
    }

    private static String reason(WorkerEntity worker) {
        return worker.drainReason() == null ? null : worker.drainReason().name();
    }

    private static WorkerView.ServedPool toServedPool(PoolState pool) {
        return new WorkerView.ServedPool(pool.id(), pool.key().environment(), pool.key().tenantId(), pool.key().jobType(), pool.transport(), pool.destination());
    }
}
