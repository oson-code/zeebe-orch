package uz.osoncode.zeebeorch.api.answer;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;

/**
 * What an ad-hoc sub-process does next.
 *
 * @param activateElements             elements to start.
 * @param completionConditionFulfilled whether the sub-process is finished; null for no.
 * @param cancelRemainingInstances     whether to cancel elements still running when it finishes; null for no.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AdHocResult(List<Activation> activateElements, Boolean completionConditionFulfilled, Boolean cancelRemainingInstances) {

    public AdHocResult {
        completionConditionFulfilled = Boolean.TRUE.equals(completionConditionFulfilled);
        cancelRemainingInstances = Boolean.TRUE.equals(cancelRemainingInstances);
    }

    /**
     * An element to start.
     *
     * @param elementId the BPMN element id.
     * @param variables variables local to it, or null.
     */
    public record Activation(String elementId, Map<String, Object> variables) {
    }
}
