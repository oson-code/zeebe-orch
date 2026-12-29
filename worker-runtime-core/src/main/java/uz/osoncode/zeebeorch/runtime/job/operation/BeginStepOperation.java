package uz.osoncode.zeebeorch.runtime.job.operation;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.client.StepInDoubtException;
import uz.osoncode.zeebeorch.runtime.exception.HostCallException;
import uz.osoncode.zeebeorch.runtime.job.HostOperation;
import uz.osoncode.zeebeorch.runtime.job.JobContext;

/** Asks whether a run-once step still has to be done. */
@Component
public class BeginStepOperation implements HostOperation {

    @Override
    public String name() {
        return "once.begin";
    }

    @Override
    public Object run(JobContext context, JsonNode arguments) {
        try {
            return context.job().beginStep(StepName.of(arguments));
        } catch (StepInDoubtException e) {
            throw new HostCallException("StepInDoubt", e.getMessage(), true, null);
        }
    }
}
