package uz.osoncode.zeebeorch.runtime.exception;

/** A host call failed. The code of the worker gets to see all of this. */
public class HostCallException extends RuntimeException {

    private final String type;
    private final boolean outcomeUnknown;
    private final Integer status;

    /**
     * @param type           a short name that code can check for, such as {@code HttpRefused}.
     * @param outcomeUnknown whether something may have happened outside.
     * @param status         an HTTP status, or null.
     */
    public HostCallException(String type, String message, boolean outcomeUnknown, Integer status) {
        super(message);
        this.type = type;
        this.outcomeUnknown = outcomeUnknown;
        this.status = status;
    }

    /** A failure after which nothing has happened. */
    public static HostCallException harmless(String type, String message) {
        return new HostCallException(type, message, false, null);
    }

    public String type() {
        return type;
    }

    public boolean outcomeUnknown() {
        return outcomeUnknown;
    }

    public Integer status() {
        return status;
    }
}
