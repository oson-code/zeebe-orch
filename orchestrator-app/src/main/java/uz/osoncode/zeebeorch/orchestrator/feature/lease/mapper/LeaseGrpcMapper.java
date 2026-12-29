package uz.osoncode.zeebeorch.orchestrator.feature.lease.mapper;

import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.api.answer.AdHocResult;
import uz.osoncode.zeebeorch.api.answer.BusinessError;
import uz.osoncode.zeebeorch.api.answer.Completion;
import uz.osoncode.zeebeorch.api.answer.Failure;
import uz.osoncode.zeebeorch.api.answer.TaskCorrections;
import uz.osoncode.zeebeorch.api.answer.TaskListenerResult;
import uz.osoncode.zeebeorch.api.enums.EffectStatus;
import uz.osoncode.zeebeorch.api.lease.AnswerResponse;
import uz.osoncode.zeebeorch.api.lease.BpmnErrorRequest;
import uz.osoncode.zeebeorch.api.lease.CompleteRequest;
import uz.osoncode.zeebeorch.api.lease.EffectBeginResponse;
import uz.osoncode.zeebeorch.api.lease.EffectFinishRequest;
import uz.osoncode.zeebeorch.api.lease.FailRequest;
import uz.osoncode.zeebeorch.api.lease.JobChangeRequest;
import uz.osoncode.zeebeorch.api.lease.Lease;
import uz.osoncode.zeebeorch.api.lease.LeaseHeartbeatResponse;
import uz.osoncode.zeebeorch.grpc.v1.WorkerProto;
import uz.osoncode.zeebeorch.orchestrator.common.web.GrpcFormat;

/** Between the gRPC messages about jobs and the types of the HTTP API. */
@Component
@RequiredArgsConstructor
public class LeaseGrpcMapper {

    private static final String VARIABLES = "variables_json";

    private final GrpcFormat format;

    public Lease toLease(WorkerProto.Lease lease) {
        return new Lease(lease.getWorkerId(), lease.getClaimId(), lease.getLeaseToken(), lease.getFencingEpoch());
    }

    public CompleteRequest toRequest(WorkerProto.CompleteRequest message) {
        Completion result = new Completion(message.hasVariablesJson() ? format.jsonObject(VARIABLES, message.getVariablesJson()) : null, message.hasBusinessId() ? message.getBusinessId() : null,
                message.hasTaskResult() ? toTaskResult(message.getTaskResult()) : null, message.hasAdHocResult() ? toAdHocResult(message.getAdHocResult()) : null);
        return new CompleteRequest(toLease(message.getLease()), result);
    }

    public FailRequest toRequest(WorkerProto.FailRequest message) {
        Failure failure = new Failure(message.hasRetries() ? message.getRetries() : null, message.hasRetryBackoffMs() ? message.getRetryBackoffMs() : null,
                message.hasErrorMessage() ? message.getErrorMessage() : null, message.hasVariablesJson() ? format.jsonObject(VARIABLES, message.getVariablesJson()) : null);
        return new FailRequest(toLease(message.getLease()), failure);
    }

    public BpmnErrorRequest toRequest(WorkerProto.ThrowBpmnErrorRequest message) {
        BusinessError error = new BusinessError(message.getErrorCode(), message.hasErrorMessage() ? message.getErrorMessage() : null,
                message.hasVariablesJson() ? format.jsonObject(VARIABLES, message.getVariablesJson()) : null);
        return new BpmnErrorRequest(toLease(message.getLease()), error);
    }

    public JobChangeRequest toRequest(WorkerProto.ChangeJobRequest message) {
        return new JobChangeRequest(toLease(message.getLease()), message.hasRetries() ? message.getRetries() : null, message.hasPriority() ? message.getPriority() : null,
                message.hasTimeoutMs() ? message.getTimeoutMs() : null);
    }

    public EffectFinishRequest toRequest(WorkerProto.FinishStepRequest message) {
        return new EffectFinishRequest(toLease(message.getLease()), message.hasResultJson() ? format.jsonValue("result_json", message.getResultJson()) : null);
    }

    public WorkerProto.LeaseHeartbeatResponse toMessage(LeaseHeartbeatResponse response) {
        return WorkerProto.LeaseHeartbeatResponse.newBuilder().setLeaseExpiresAt(GrpcFormat.timestamp(response.leaseExpiresAt())).setCancelRequested(response.cancelRequested())
                .setDesiredState(GrpcFormat.desiredState(response.desiredState())).build();
    }

    public WorkerProto.AnswerResponse toMessage(AnswerResponse response) {
        return WorkerProto.AnswerResponse.newBuilder().setRepeatedAnswer(response.repeated()).build();
    }

    public WorkerProto.BeginStepResponse toMessage(EffectBeginResponse response) {
        WorkerProto.BeginStepResponse.Builder message = WorkerProto.BeginStepResponse.newBuilder().setStatus(toMessage(response.status()));
        Optional.ofNullable(response.result()).map(format::jsonText).ifPresent(message::setResultJson);
        return message.build();
    }

    private static WorkerProto.BeginStepResponse.Status toMessage(EffectStatus status) {
        return switch (status) {
            case PROCEED -> WorkerProto.BeginStepResponse.Status.STATUS_PROCEED;
            case ALREADY_DONE -> WorkerProto.BeginStepResponse.Status.STATUS_ALREADY_DONE;
            case IN_DOUBT -> WorkerProto.BeginStepResponse.Status.STATUS_IN_DOUBT;
        };
    }

    private static TaskListenerResult toTaskResult(WorkerProto.TaskListenerResult result) {
        return new TaskListenerResult(result.getDenied(), result.hasDeniedReason() ? result.getDeniedReason() : null, result.hasCorrections() ? toCorrections(result.getCorrections()) : null);
    }

    private static TaskCorrections toCorrections(WorkerProto.TaskCorrections corrections) {
        return new TaskCorrections(corrections.hasAssignee() ? corrections.getAssignee() : null, corrections.hasDueDate() ? corrections.getDueDate() : null,
                corrections.hasFollowUpDate() ? corrections.getFollowUpDate() : null, corrections.hasCandidateUsers() ? List.copyOf(corrections.getCandidateUsers().getValuesList()) : null,
                corrections.hasCandidateGroups() ? List.copyOf(corrections.getCandidateGroups().getValuesList()) : null, corrections.hasPriority() ? corrections.getPriority() : null);
    }

    private AdHocResult toAdHocResult(WorkerProto.AdHocResult result) {
        List<AdHocResult.Activation> elements = result.getActivateElementsList().stream()
                .map(element -> new AdHocResult.Activation(element.getElementId(), element.hasVariablesJson() ? format.jsonObject(VARIABLES, element.getVariablesJson()) : null)).toList();
        return new AdHocResult(elements, result.getCompletionConditionFulfilled(), result.getCancelRemainingInstances());
    }
}
