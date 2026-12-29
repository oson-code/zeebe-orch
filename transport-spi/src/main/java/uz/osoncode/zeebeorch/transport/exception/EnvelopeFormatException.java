package uz.osoncode.zeebeorch.transport.exception;

/** A message that is not a job envelope. Retrying cannot help. */
public class EnvelopeFormatException extends RuntimeException {

    public EnvelopeFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}
