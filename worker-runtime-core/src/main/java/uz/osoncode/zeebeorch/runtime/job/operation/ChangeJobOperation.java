package uz.osoncode.zeebeorch.runtime.job.operation;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.client.RefusedException;
import uz.osoncode.zeebeorch.client.UnreachableException;
import uz.osoncode.zeebeorch.runtime.exception.HostCallException;
import uz.osoncode.zeebeorch.runtime.job.HostOperation;
import uz.osoncode.zeebeorch.runtime.job.JobContext;

/** Changes the retries or priority of the job. */
@Component
public class ChangeJobOperation implements HostOperation {

    @Override
    public String name() {
        return "change";
    }

    @Override
    public Object run(JobContext context, JsonNode arguments) {
        JsonNode retries = arguments.path("retries");
        JsonNode priority = arguments.path("priority");
        try {
            context.job().change(retries.isInt() ? retries.asInt() : null, priority.isInt() ? priority.asInt() : null);
        } catch (RefusedException | UnreachableException e) {
            throw HostCallException.harmless("ChangeRefused", e.getMessage());
        }
        return null;
    }
}
