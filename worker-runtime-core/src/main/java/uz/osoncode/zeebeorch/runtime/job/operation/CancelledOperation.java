package uz.osoncode.zeebeorch.runtime.job.operation;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.runtime.job.HostOperation;
import uz.osoncode.zeebeorch.runtime.job.JobContext;

/** Tells whether the job is not wanted any more. */
@Component
public class CancelledOperation implements HostOperation {

    @Override
    public String name() {
        return "cancelled";
    }

    @Override
    public Object run(JobContext context, JsonNode arguments) {
        return context.job().cancelled();
    }
}
