package uz.osoncode.zeebeorch.transport.exception;

/** A broker call failed. The message may or may not have been stored, so publishing again must be harmless. */
public class TransportException extends RuntimeException {

    public TransportException(String message, Throwable cause) {
        super(message, cause);
    }

    public TransportException(String message) {
        super(message);
    }
}
