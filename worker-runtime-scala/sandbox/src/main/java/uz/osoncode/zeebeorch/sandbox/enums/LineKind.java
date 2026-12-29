package uz.osoncode.zeebeorch.sandbox.enums;

import java.util.Arrays;
import java.util.Optional;

/** What a line between the runtime, the sandbox and a guest program is about. The first letter of a line says so. */
public enum LineKind {
    /** The first line of a connection: what to start. */
    START('S'),
    /** The sandbox needs these libraries before it can start the program. */
    NEED('N'),
    /** One of these libraries. */
    LIBRARY('L'),
    /** A job, or a text to compile. */
    JOB('J'),
    /** The result of a call. */
    REPLY('R'),
    /** The guest program can take jobs. */
    READY('K'),
    /** The guest program cannot run at all. */
    BROKEN('F'),
    /** The guest program asks for something. */
    CALL('C'),
    /** The guest program finished a job. */
    DONE('D'),
    /** The guest program ended. Only the sandbox itself says this. */
    ENDED('X');

    private final char letter;

    LineKind(char letter) {
        this.letter = letter;
    }

    public char letter() {
        return letter;
    }

    public static Optional<LineKind> of(int letter) {
        return Arrays.stream(values()).filter(kind -> kind.letter == letter).findFirst();
    }

    /** @return whether a guest program may send this. */
    public boolean fromGuest() {
        return this == READY || this == BROKEN || this == CALL || this == DONE;
    }
}
