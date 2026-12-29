package uz.osoncode.zeebeorch.client;

/**
 * Thrown inside {@link Job#once} to say that the step certainly did not happen, for example because the connection was
 * refused. A later run of the job may then try it again.
 */
public class StepNotDoneException extends RuntimeException {

    /**
     * @param message what went wrong.
     * @param cause   the reason, or null.
     */
    public StepNotDoneException(String message, Throwable cause) {
        super(message, cause);
    }
}
