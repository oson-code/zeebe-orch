package uz.osoncode.zeebeorch.api.answer;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What a user task listener decided. It either denies the change or corrects the task, never both.
 *
 * @param denied       whether to refuse the change. Possible for assigning, updating and completing. Null for no.
 * @param deniedReason why, or null.
 * @param corrections  changes to the task, or null.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TaskListenerResult(Boolean denied, String deniedReason, TaskCorrections corrections) {

    public TaskListenerResult {
        denied = Boolean.TRUE.equals(denied);
    }
}
