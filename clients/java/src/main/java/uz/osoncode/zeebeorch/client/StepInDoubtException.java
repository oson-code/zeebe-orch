package uz.osoncode.zeebeorch.client;

import java.text.MessageFormat;

/**
 * A step that must happen once was started by an earlier run, and nobody knows whether it happened. The job is now held
 * for a person. Let this exception pass.
 */
public class StepInDoubtException extends RuntimeException {

    StepInDoubtException(String step) {
        super(MessageFormat.format("step {0} was started before and its outcome is unknown", step));
    }
}
