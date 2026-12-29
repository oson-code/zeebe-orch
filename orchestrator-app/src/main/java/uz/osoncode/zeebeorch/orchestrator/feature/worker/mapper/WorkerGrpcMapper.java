package uz.osoncode.zeebeorch.orchestrator.feature.worker.mapper;

import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.api.worker.RegisterRequest;
import uz.osoncode.zeebeorch.api.worker.RegisterResponse;
import uz.osoncode.zeebeorch.api.worker.WorkerHeartbeatResponse;
import uz.osoncode.zeebeorch.grpc.v1.WorkerProto;
import uz.osoncode.zeebeorch.orchestrator.common.web.GrpcFormat;

/** Between the gRPC messages about workers and the types of the HTTP API. */
@Component
public class WorkerGrpcMapper {

    public RegisterRequest toRequest(WorkerProto.RegisterRequest message) {
        List<RegisterRequest.JobTypeBinding> jobTypes = message.getJobTypesList().stream().map(binding -> new RegisterRequest.JobTypeBinding(binding.getJobType(), binding.getHeaderMatchersMap())).toList();
        return new RegisterRequest(message.getWorkerId(), message.getEnvironment(), message.getTenantId(), jobTypes, message.hasChannel() ? toChannel(message.getChannel()) : null,
                List.copyOf(message.getCapabilitiesList()), message.getCanary(), message.hasOwnerEpoch() ? message.getOwnerEpoch() : null, message.getMetadataMap());
    }

    public WorkerProto.RegisterResponse toMessage(RegisterResponse response) {
        return WorkerProto.RegisterResponse.newBuilder().setWorkerId(response.workerId()).setOwnerEpoch(response.ownerEpoch()).setHeartbeatIntervalSeconds(response.heartbeatIntervalSeconds())
                .addAllSubscriptions(response.subscriptions().stream().map(WorkerGrpcMapper::toMessage).toList()).build();
    }

    public WorkerProto.WorkerHeartbeatResponse toMessage(WorkerHeartbeatResponse response) {
        WorkerProto.WorkerHeartbeatResponse.Builder message = WorkerProto.WorkerHeartbeatResponse.newBuilder().setState(response.state()).setDesiredState(GrpcFormat.desiredState(response.desiredState())).setInFlight(response.inFlight());
        Optional.ofNullable(response.drainDeadline()).map(GrpcFormat::timestamp).ifPresent(message::setDrainDeadline);
        Optional.ofNullable(response.drainReason()).ifPresent(message::setDrainReason);
        return message.build();
    }

    private static RegisterRequest.ChannelRequest toChannel(WorkerProto.RegisterRequest.Channel channel) {
        return new RegisterRequest.ChannelRequest(channel.getTransport(), channel.hasDestination() ? channel.getDestination() : null, channel.hasConsumerGroup() ? channel.getConsumerGroup() : null);
    }

    private static WorkerProto.RegisterResponse.Subscription toMessage(RegisterResponse.Subscription subscription) {
        return WorkerProto.RegisterResponse.Subscription.newBuilder().setJobType(subscription.jobType()).setPoolId(subscription.poolId().toString()).setTransport(subscription.transport())
                .setDestination(subscription.destination()).setConsumerGroup(subscription.consumerGroup()).setDecision(subscription.decision()).build();
    }
}
