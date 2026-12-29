package uz.osoncode.zeebeorch.runtime.job.operation;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.runtime.job.HostOperation;
import uz.osoncode.zeebeorch.runtime.job.JobContext;

/** Stores the result of a run-once step. */
@Component
public class FinishStepOperation implements HostOperation {

    @Override
    public String name() {
        return "once.finish";
    }

    @Override
    public Object run(JobContext context, JsonNode arguments) {
        context.job().finishStep(StepName.of(arguments), arguments.get("result"));
        return null;
    }
}
