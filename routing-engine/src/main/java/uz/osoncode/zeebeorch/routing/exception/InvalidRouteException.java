package uz.osoncode.zeebeorch.routing.exception;

/** A route that breaks a rule. */
public class InvalidRouteException extends RuntimeException {

    public InvalidRouteException(String message) {
        super(message);
    }
}
