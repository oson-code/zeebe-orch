package uz.osoncode.zeebeorch.routing.exception;

/** A worker state change the lifecycle does not allow. */
public class IllegalTransitionException extends RuntimeException {

    public IllegalTransitionException(String message) {
        super(message);
    }
}
