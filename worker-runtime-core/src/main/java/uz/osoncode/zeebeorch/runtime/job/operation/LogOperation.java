package uz.osoncode.zeebeorch.runtime.job.operation;

import java.util.Arrays;
import org.slf4j.event.Level;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.runtime.job.HostOperation;
import uz.osoncode.zeebeorch.runtime.job.JobContext;

/** Writes to the log. */
@Component
public class LogOperation implements HostOperation {

    @Override
    public String name() {
        return "log";
    }

    @Override
    public Object run(JobContext context, JsonNode arguments) {
        JsonNode data = arguments.get("data");
        context.log().write(levelOf(arguments.path("level").asString("INFO")), arguments.path("message").asString(""), data == null || data.isNull() ? null : data.toString());
        return null;
    }

    private static Level levelOf(String name) {
        return Arrays.stream(Level.values()).filter(level -> level.name().equalsIgnoreCase(name)).findFirst().orElse(Level.INFO);
    }
}
