package uz.osoncode.zeebeorch.spring;

import io.camunda.client.api.command.CompleteAdHocSubProcessResultStep1;
import io.camunda.client.api.command.CompleteAdHocSubProcessResultStep1.CompleteAdHocSubProcessResultStep2;
import io.camunda.client.api.command.enums.JobResultType;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import uz.osoncode.zeebeorch.api.answer.AdHocResult;

/** Records what a worker of an ad-hoc sub-process decides. */
final class CamundaAdHocResult implements CompleteAdHocSubProcessResultStep2 {

    private final Values values;
    private final List<AdHocResult.Activation> activations = new ArrayList<>();
    private boolean fulfilled;
    private boolean cancelRemaining;

    CamundaAdHocResult(Values values) {
        this.values = values;
    }

    /** @return what was decided. */
    AdHocResult result() {
        return new AdHocResult(activations, fulfilled, cancelRemaining);
    }

    @Override
    public JobResultType getType() {
        return JobResultType.AD_HOC_SUB_PROCESS;
    }

    @Override
    public CompleteAdHocSubProcessResultStep2 activateElement(String elementId) {
        activations.add(new AdHocResult.Activation(elementId, new HashMap<>()));
        return this;
    }

    @Override
    public CompleteAdHocSubProcessResultStep1 completionConditionFulfilled(boolean isFulfilled) {
        fulfilled = isFulfilled;
        return this;
    }

    @Override
    public CompleteAdHocSubProcessResultStep1 cancelRemainingInstances(boolean cancel) {
        cancelRemaining = cancel;
        return this;
    }

    @Override
    public CompleteAdHocSubProcessResultStep1 variables(Map<String, Object> variables) {
        activations.getLast().variables().putAll(variables);
        return this;
    }

    @Override
    public CompleteAdHocSubProcessResultStep1 variables(Object variables) {
        return variables(values.properties(variables));
    }

    @Override
    public CompleteAdHocSubProcessResultStep1 variables(String variables) {
        return variables(values.parse(variables));
    }

    @Override
    public CompleteAdHocSubProcessResultStep1 variables(InputStream variables) {
        return variables(Values.text(variables));
    }

    @Override
    public CompleteAdHocSubProcessResultStep1 variable(String key, Object value) {
        activations.getLast().variables().put(key, value);
        return this;
    }
}
