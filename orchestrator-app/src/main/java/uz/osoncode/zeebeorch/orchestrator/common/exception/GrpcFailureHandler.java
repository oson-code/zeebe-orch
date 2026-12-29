package uz.osoncode.zeebeorch.orchestrator.common.exception;

import com.google.protobuf.Any;
import com.google.rpc.ErrorInfo;
import com.google.rpc.Status;
import io.grpc.StatusException;
import io.grpc.protobuf.StatusProto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.grpc.server.exception.GrpcExceptionHandler;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.exception.CamundaUnavailableException;
import uz.osoncode.zeebeorch.routing.exception.IllegalTransitionException;
import uz.osoncode.zeebeorch.routing.exception.InvalidRouteException;
import uz.osoncode.zeebeorch.transport.exception.TransportException;

/** Does for gRPC what {@link GlobalExceptionHandler} does for HTTP. The error code travels as the reason of an ErrorInfo. */
@Slf4j
@Component
public class GrpcFailureHandler implements GrpcExceptionHandler {

    private static final String DOMAIN = "zeebe-orch";

    @Override
    public StatusException handleException(Throwable failure) {
        return switch (failure) {
            case OrchestratorException refused -> refuse(refused.getCode(), refused.getMessage());
            case InvalidRouteException broken -> refuse(ErrorCode.CONFLICT, broken.getMessage());
            case IllegalTransitionException broken -> refuse(ErrorCode.CONFLICT, broken.getMessage());
            case DataIntegrityViolationException value when UnstorableValue.caused(value) -> refuse(ErrorCode.INVALID_REQUEST, UnstorableValue.MESSAGE);
            case TransportException broker -> upstreamFailed(ErrorCode.UPSTREAM_UNAVAILABLE, broker);
            case CamundaUnavailableException camunda -> upstreamFailed(camunda.isNeverSent() ? ErrorCode.UPSTREAM_UNAVAILABLE : ErrorCode.OUTCOME_UNKNOWN, camunda);
            default -> unexpected(failure);
        };
    }

    private static StatusException upstreamFailed(ErrorCode code, RuntimeException failure) {
        log.warn("a call to another system failed", failure);
        return refuse(code, failure.getMessage());
    }

    private static StatusException unexpected(Throwable failure) {
        log.error("a gRPC call failed", failure);
        return refuse(ErrorCode.INTERNAL, "something went wrong here");
    }

    private static StatusException refuse(ErrorCode code, String message) {
        ErrorInfo reason = ErrorInfo.newBuilder().setDomain(DOMAIN).setReason(code.name()).build();
        return StatusProto.toStatusException(Status.newBuilder().setCode(ErrorStatus.grpc(code).value()).setMessage(message).addDetails(Any.pack(reason)).build());
    }
}
