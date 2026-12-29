package uz.osoncode.zeebeorch.runtime.job.operation;

import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.runtime.exception.HostCallException;

/** Reads the name of a run-once step. */
final class StepName {

    private static final int MAX_LENGTH = 128;

    private StepName() {
    }

    static String of(JsonNode arguments) {
        String name = arguments.path("name").asString("");
        if (name.isBlank() || name.length() > MAX_LENGTH) {
            throw HostCallException.harmless("BadArguments", "a step needs a name of at most 128 characters");
        }
        return name;
    }
}
