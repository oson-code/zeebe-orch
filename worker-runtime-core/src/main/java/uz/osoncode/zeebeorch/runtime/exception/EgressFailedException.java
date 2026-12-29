package uz.osoncode.zeebeorch.runtime.exception;

/** A call to the outside got no usable answer. */
public class EgressFailedException extends RuntimeException {

    private final boolean maybeSent;

    /** @param maybeSent whether the other side may have received the request. */
    public EgressFailedException(String message, boolean maybeSent, Throwable cause) {
        super(message, cause);
        this.maybeSent = maybeSent;
    }

    public boolean maybeSent() {
        return maybeSent;
    }
}
