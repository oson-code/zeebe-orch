package uz.osoncode.zeebeorch.api.answer;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Map;

/**
 * The job is done. Which fields are allowed depends on the kind of job; the orchestrator refuses the others with 422.
 *
 * @param variables   variables to write to the process. Not allowed for task listeners.
 * @param businessId  a business id for the process instance, or null.
 * @param taskResult  the verdict of a user task listener, or null.
 * @param adHocResult the next steps of an ad-hoc sub-process, or null.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Completion(Map<String, Object> variables, String businessId, TaskListenerResult taskResult, AdHocResult adHocResult) {

    public static Completion of(Map<String, Object> variables) {
        return new Completion(variables, null, null, null);
    }
}
