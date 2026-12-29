package uz.osoncode.zeebeorch.orchestrator.feature.access.config;

import io.grpc.Contexts;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.StatusException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.orchestrator.common.exception.GrpcFailureHandler;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.GrpcCaller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.service.CallerService;

/** Reads the token of a gRPC call. Calls without one pass, because health checks have none; the others then refuse them. */
@Component
@GlobalServerInterceptor
@RequiredArgsConstructor
class GrpcCallerInterceptor implements ServerInterceptor {

    private static final Metadata.Key<String> AUTHORIZATION = Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);

    private final BearerTokens tokens;
    private final CallerService callers;
    private final GrpcFailureHandler failures;

    @Override
    public <Q, A> ServerCall.Listener<Q> interceptCall(ServerCall<Q, A> call, Metadata headers, ServerCallHandler<Q, A> next) {
        String header = headers.get(AUTHORIZATION);
        if (header == null) {
            return next.startCall(call, headers);
        }
        try {
            return Contexts.interceptCall(GrpcCaller.with(identify(header)), call, headers, next);
        } catch (OrchestratorException e) {
            StatusException refusal = failures.handleException(e);
            call.close(refusal.getStatus(), refusal.getTrailers());
            return new ServerCall.Listener<>() {
            };
        }
    }

    private Caller identify(String header) {
        return Optional.of(header).filter(BearerTokens::isBearer).flatMap(tokens::identify).map(callers::caller)
                .orElseThrow(() -> new OrchestratorException(ErrorCode.UNAUTHENTICATED, "unknown or expired token"));
    }
}
