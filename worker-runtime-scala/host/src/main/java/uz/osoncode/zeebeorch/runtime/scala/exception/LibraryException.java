package uz.osoncode.zeebeorch.runtime.scala.exception;

/** The libraries of a version cannot be fetched. The message is for its author. */
public class LibraryException extends RuntimeException {

    public LibraryException(String message) {
        super(message);
    }
}
