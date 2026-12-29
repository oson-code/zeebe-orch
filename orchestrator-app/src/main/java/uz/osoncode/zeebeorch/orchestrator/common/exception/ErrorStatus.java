package uz.osoncode.zeebeorch.orchestrator.common.exception;

import io.grpc.Status;
import org.springframework.http.HttpStatus;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;

/** The HTTP and gRPC status of each error code. */
public final class ErrorStatus {

    private ErrorStatus() {
    }

    public static HttpStatus of(ErrorCode code) {
        return switch (code) {
            case ROUTE_CONFLICT, FENCE_REJECT, STALE_LEASE, ALREADY_CLAIMED, NOT_CLAIMED, ALREADY_SETTLED, CONFLICT, OUTCOME_UNKNOWN -> HttpStatus.CONFLICT;
            case DENY_GRANT -> HttpStatus.FORBIDDEN;
            case DENY_CAPABILITY, ANSWER_NOT_ALLOWED -> HttpStatus.UNPROCESSABLE_CONTENT;
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
            case UPSTREAM_UNAVAILABLE -> HttpStatus.BAD_GATEWAY;
            case INTERNAL -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
    }

    public static Status.Code grpc(ErrorCode code) {
        return switch (code) {
            case STALE_LEASE, NOT_CLAIMED, ANSWER_NOT_ALLOWED, DENY_CAPABILITY, FENCE_REJECT -> Status.Code.FAILED_PRECONDITION;
            case ROUTE_CONFLICT, ALREADY_CLAIMED, ALREADY_SETTLED, CONFLICT -> Status.Code.ALREADY_EXISTS;
            case DENY_GRANT -> Status.Code.PERMISSION_DENIED;
            case INVALID_REQUEST -> Status.Code.INVALID_ARGUMENT;
            case NOT_FOUND -> Status.Code.NOT_FOUND;
            case UNAUTHENTICATED -> Status.Code.UNAUTHENTICATED;
            case UPSTREAM_UNAVAILABLE -> Status.Code.UNAVAILABLE;
            case OUTCOME_UNKNOWN -> Status.Code.UNKNOWN;
            case INTERNAL -> Status.Code.INTERNAL;
        };
    }
}
