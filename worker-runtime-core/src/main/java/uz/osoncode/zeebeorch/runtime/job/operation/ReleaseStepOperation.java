package uz.osoncode.zeebeorch.runtime.job.operation;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.runtime.job.HostOperation;
import uz.osoncode.zeebeorch.runtime.job.JobContext;

/** Says that a run-once step certainly did not happen. */
@Component
public class ReleaseStepOperation implements HostOperation {

    @Override
    public String name() {
        return "once.release";
    }

    @Override
    public Object run(JobContext context, JsonNode arguments) {
        context.job().releaseStep(StepName.of(arguments));
        return null;
    }
}
