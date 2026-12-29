package uz.osoncode.zeebeorch.orchestrator.common.exception;

import java.text.MessageFormat;
import lombok.Getter;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;

/** A refused request. The code tells programs why, the message tells people. */
@Getter
public class OrchestratorException extends RuntimeException {

    private final ErrorCode code;

    public OrchestratorException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public OrchestratorException(ErrorCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public static OrchestratorException notFound(String what) {
        return new OrchestratorException(ErrorCode.NOT_FOUND, MessageFormat.format("{0} not found", what));
    }

    public static OrchestratorException invalid(String message) {
        return new OrchestratorException(ErrorCode.INVALID_REQUEST, message);
    }

    public static OrchestratorException conflict(String message) {
        return new OrchestratorException(ErrorCode.CONFLICT, message);
    }
}
