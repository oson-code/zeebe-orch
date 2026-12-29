package uz.osoncode.zeebeorch.runtime.exception;

/** A call to the outside was not allowed. Nothing was sent. */
public class EgressRefusedException extends RuntimeException {

    public EgressRefusedException(String message) {
        super(message);
    }
}
