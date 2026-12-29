package uz.osoncode.zeebeorch.orchestrator.common.exception;

import java.sql.SQLException;
import org.springframework.dao.DataIntegrityViolationException;

/** Recognises failures that come from a value and not from a race or a mistake here. Trying again cannot help. */
public final class UnstorableValue {

    public static final String MESSAGE = "a value is too long or has a character that cannot be stored, such as NUL";

    // the class of SQL states for bad data
    private static final String DATA_EXCEPTION = "22";

    private UnstorableValue() {
    }

    public static boolean caused(DataIntegrityViolationException failure) {
        return failure.getMostSpecificCause() instanceof SQLException cause && cause.getSQLState() != null && cause.getSQLState().startsWith(DATA_EXCEPTION);
    }
}
