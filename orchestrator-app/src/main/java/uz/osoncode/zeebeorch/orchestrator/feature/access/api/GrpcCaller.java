package uz.osoncode.zeebeorch.orchestrator.feature.access.api;

import io.grpc.Context;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;

/** Who makes the current gRPC call. */
public final class GrpcCaller {

    private static final Context.Key<Caller> KEY = Context.key("caller");

    private GrpcCaller() {
    }

    /** @throws OrchestratorException when the call carries no token. */
    public static Caller current() {
        Caller caller = KEY.get();
        if (caller == null) {
            throw new OrchestratorException(ErrorCode.UNAUTHENTICATED, "send a token first");
        }
        return caller;
    }

    /** @return the current context with a caller, for the interceptor that reads the token. */
    public static Context with(Caller caller) {
        return Context.current().withValue(KEY, caller);
    }
}
