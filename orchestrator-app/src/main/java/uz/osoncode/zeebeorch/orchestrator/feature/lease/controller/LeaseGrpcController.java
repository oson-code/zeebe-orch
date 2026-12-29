package uz.osoncode.zeebeorch.orchestrator.feature.lease.controller;

import io.grpc.stub.StreamObserver;
import java.text.MessageFormat;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.grpc.server.service.GrpcService;
import uz.osoncode.zeebeorch.api.lease.AbandonRequest;
import uz.osoncode.zeebeorch.api.lease.BpmnErrorRequest;
import uz.osoncode.zeebeorch.api.lease.CompleteRequest;
import uz.osoncode.zeebeorch.api.lease.EffectBeginRequest;
import uz.osoncode.zeebeorch.api.lease.EffectReleaseRequest;
import uz.osoncode.zeebeorch.api.lease.FailRequest;
import uz.osoncode.zeebeorch.api.lease.Lease;
import uz.osoncode.zeebeorch.grpc.v1.LeasesGrpc;
import uz.osoncode.zeebeorch.grpc.v1.WorkerProto;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.common.web.GrpcFormat;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.GrpcCaller;
import uz.osoncode.zeebeorch.orchestrator.feature.lease.mapper.LeaseGrpcMapper;
import uz.osoncode.zeebeorch.orchestrator.feature.lease.service.LeaseService;

/** {@link LeaseController} over gRPC. */
@GrpcService
@RequiredArgsConstructor
public class LeaseGrpcController extends LeasesGrpc.LeasesImplBase {

    private static final int LONGEST_STEP_NAME = 128;

    private final LeaseService leases;
    private final LeaseGrpcMapper mapper;
    private final GrpcFormat format;

    @Override
    public void heartbeat(WorkerProto.LeaseHeartbeatRequest message, StreamObserver<WorkerProto.LeaseHeartbeatResponse> caller) {
        Lease lease = format.checked(mapper.toLease(message.getLease()));
        GrpcFormat.answer(caller, mapper.toMessage(leases.heartbeat(GrpcCaller.current(), id(message.getDispatchId()), lease)));
    }

    @Override
    public void complete(WorkerProto.CompleteRequest message, StreamObserver<WorkerProto.AnswerResponse> caller) {
        CompleteRequest request = format.checked(mapper.toRequest(message));
        GrpcFormat.answer(caller, mapper.toMessage(leases.complete(GrpcCaller.current(), id(message.getDispatchId()), request)));
    }

    @Override
    public void fail(WorkerProto.FailRequest message, StreamObserver<WorkerProto.AnswerResponse> caller) {
        FailRequest request = format.checked(mapper.toRequest(message));
        GrpcFormat.answer(caller, mapper.toMessage(leases.fail(GrpcCaller.current(), id(message.getDispatchId()), request)));
    }

    @Override
    public void throwBpmnError(WorkerProto.ThrowBpmnErrorRequest message, StreamObserver<WorkerProto.AnswerResponse> caller) {
        BpmnErrorRequest request = format.checked(mapper.toRequest(message));
        GrpcFormat.answer(caller, mapper.toMessage(leases.bpmnError(GrpcCaller.current(), id(message.getDispatchId()), request)));
    }

    @Override
    public void abandon(WorkerProto.AbandonRequest message, StreamObserver<WorkerProto.AbandonResponse> caller) {
        AbandonRequest request = format.checked(new AbandonRequest(mapper.toLease(message.getLease()), message.hasReason() ? message.getReason() : null));
        leases.abandon(GrpcCaller.current(), id(message.getDispatchId()), request);
        GrpcFormat.answer(caller, WorkerProto.AbandonResponse.getDefaultInstance());
    }

    @Override
    public void changeJob(WorkerProto.ChangeJobRequest message, StreamObserver<WorkerProto.ChangeJobResponse> caller) {
        leases.change(GrpcCaller.current(), id(message.getDispatchId()), format.checked(mapper.toRequest(message)));
        GrpcFormat.answer(caller, WorkerProto.ChangeJobResponse.getDefaultInstance());
    }

    @Override
    public void beginStep(WorkerProto.BeginStepRequest message, StreamObserver<WorkerProto.BeginStepResponse> caller) {
        EffectBeginRequest request = format.checked(new EffectBeginRequest(mapper.toLease(message.getLease()), message.getBeginToken()));
        GrpcFormat.answer(caller, mapper.toMessage(leases.beginEffect(GrpcCaller.current(), id(message.getDispatchId()), step(message.getStep()), request)));
    }

    @Override
    public void finishStep(WorkerProto.FinishStepRequest message, StreamObserver<WorkerProto.FinishStepResponse> caller) {
        leases.finishEffect(GrpcCaller.current(), id(message.getDispatchId()), step(message.getStep()), format.checked(mapper.toRequest(message)));
        GrpcFormat.answer(caller, WorkerProto.FinishStepResponse.getDefaultInstance());
    }

    @Override
    public void releaseStep(WorkerProto.ReleaseStepRequest message, StreamObserver<WorkerProto.ReleaseStepResponse> caller) {
        EffectReleaseRequest request = format.checked(new EffectReleaseRequest(mapper.toLease(message.getLease())));
        leases.releaseEffect(GrpcCaller.current(), id(message.getDispatchId()), step(message.getStep()), request);
        GrpcFormat.answer(caller, WorkerProto.ReleaseStepResponse.getDefaultInstance());
    }

    private UUID id(String text) {
        return format.uuid("dispatch_id", text);
    }

    private static String step(String name) {
        if (name.isBlank() || name.length() > LONGEST_STEP_NAME) {
            throw OrchestratorException.invalid(MessageFormat.format("step must have 1 to {0} characters", LONGEST_STEP_NAME));
        }
        return name;
    }
}
