package uz.osoncode.zeebeorch.client;

import uz.osoncode.zeebeorch.api.enums.ErrorCode;

/** The orchestrator refused a call. */
public class RefusedException extends RuntimeException {

    private final int status;
    private final ErrorCode code;

    /**
     * @param status  the HTTP status.
     * @param code    why, or null when the answer did not come from the orchestrator itself.
     * @param message why, for people.
     */
    public RefusedException(int status, ErrorCode code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    /** @return the HTTP status. */
    public int status() {
        return status;
    }

    /** @return why, or null when the answer did not come from the orchestrator itself. */
    public ErrorCode code() {
        return code;
    }
}
