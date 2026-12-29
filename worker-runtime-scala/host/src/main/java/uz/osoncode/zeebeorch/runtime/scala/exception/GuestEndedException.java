package uz.osoncode.zeebeorch.runtime.scala.exception;

import uz.osoncode.zeebeorch.sandbox.protocol.End;

/** A program in the sandbox ended while something was expected of it. */
public class GuestEndedException extends RuntimeException {

    private final End end;

    public GuestEndedException(End end) {
        super(end.message());
        this.end = end;
    }

    public End end() {
        return end;
    }
}
