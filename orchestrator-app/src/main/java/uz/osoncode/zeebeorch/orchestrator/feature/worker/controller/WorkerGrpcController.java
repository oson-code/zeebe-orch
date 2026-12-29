package uz.osoncode.zeebeorch.orchestrator.feature.worker.controller;

import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import org.springframework.grpc.server.service.GrpcService;
import uz.osoncode.zeebeorch.api.worker.RegisterRequest;
import uz.osoncode.zeebeorch.api.worker.WorkerHeartbeatRequest;
import uz.osoncode.zeebeorch.grpc.v1.WorkerProto;
import uz.osoncode.zeebeorch.grpc.v1.WorkersGrpc;
import uz.osoncode.zeebeorch.orchestrator.common.web.GrpcFormat;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.GrpcCaller;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.mapper.WorkerGrpcMapper;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.service.WorkerService;

/** {@link WorkerController} over gRPC. */
@GrpcService
@RequiredArgsConstructor
public class WorkerGrpcController extends WorkersGrpc.WorkersImplBase {

    private final WorkerService workers;
    private final WorkerGrpcMapper mapper;
    private final GrpcFormat format;

    @Override
    public void register(WorkerProto.RegisterRequest message, StreamObserver<WorkerProto.RegisterResponse> caller) {
        RegisterRequest request = format.checked(mapper.toRequest(message));
        GrpcFormat.answer(caller, mapper.toMessage(workers.register(GrpcCaller.current(), request)));
    }

    @Override
    public void heartbeat(WorkerProto.WorkerHeartbeatRequest message, StreamObserver<WorkerProto.WorkerHeartbeatResponse> caller) {
        WorkerHeartbeatRequest request = format.checked(new WorkerHeartbeatRequest(message.getOwnerEpoch()));
        GrpcFormat.answer(caller, mapper.toMessage(workers.heartbeat(GrpcCaller.current(), message.getWorkerId(), request)));
    }

    @Override
    public void leave(WorkerProto.LeaveRequest message, StreamObserver<WorkerProto.WorkerHeartbeatResponse> caller) {
        GrpcFormat.answer(caller, mapper.toMessage(workers.leave(GrpcCaller.current(), message.getWorkerId())));
    }
}
