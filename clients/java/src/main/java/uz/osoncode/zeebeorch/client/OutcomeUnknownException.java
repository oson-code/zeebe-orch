package uz.osoncode.zeebeorch.client;

/**
 * Throw this when a job stopped in the middle and nobody can tell what happened, for example because a payment call got no
 * answer. The job is then held for a person instead of being repeated, unless its type is marked safe to repeat.
 */
public class OutcomeUnknownException extends RuntimeException {

    /** @param reason shown to the person who decides. */
    public OutcomeUnknownException(String reason) {
        super(reason);
    }

    /**
     * @param reason shown to the person who decides.
     * @param cause  what went wrong.
     */
    public OutcomeUnknownException(String reason, Throwable cause) {
        super(reason, cause);
    }
}
