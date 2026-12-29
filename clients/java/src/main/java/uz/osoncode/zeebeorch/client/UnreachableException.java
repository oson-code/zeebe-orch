package uz.osoncode.zeebeorch.client;

/** The orchestrator gave no usable answer. Whether the call took effect is unknown. */
public class UnreachableException extends RuntimeException {

    /**
     * @param message what went wrong.
     * @param cause   the reason, or null.
     */
    public UnreachableException(String message, Throwable cause) {
        super(message, cause);
    }
}
