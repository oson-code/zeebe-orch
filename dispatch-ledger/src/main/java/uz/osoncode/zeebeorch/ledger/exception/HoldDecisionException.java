package uz.osoncode.zeebeorch.ledger.exception;

/** A decision that does not fit the job's state, for example because someone else already decided. */
public class HoldDecisionException extends RuntimeException {

    public HoldDecisionException(String message) {
        super(message);
    }
}
