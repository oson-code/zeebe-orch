package uz.osoncode.zeebeorch.runtime.scala.exception;

/** The sandbox container does not answer. */
public class SandboxUnavailableException extends RuntimeException {

    public SandboxUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
