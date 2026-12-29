package uz.osoncode.zeebeorch.runtime.exception;

/** The orchestrator did not answer, or refused. */
public class OrchestratorUnavailableException extends RuntimeException {

    public OrchestratorUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
