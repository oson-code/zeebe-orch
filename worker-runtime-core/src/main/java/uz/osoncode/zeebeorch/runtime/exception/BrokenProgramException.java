package uz.osoncode.zeebeorch.runtime.exception;

/** The code of a version cannot run at all. */
public class BrokenProgramException extends RuntimeException {

    public BrokenProgramException(String message) {
        super(message);
    }
}
