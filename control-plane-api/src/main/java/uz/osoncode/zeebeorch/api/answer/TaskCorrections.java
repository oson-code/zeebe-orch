package uz.osoncode.zeebeorch.api.answer;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * Corrections to a user task. Null leaves a field as it is; an empty text or list clears it.
 *
 * @param assignee        the user.
 * @param dueDate         ISO-8601 date and time.
 * @param followUpDate    ISO-8601 date and time.
 * @param candidateUsers  users who may claim the task.
 * @param candidateGroups groups who may claim the task.
 * @param priority        0 to 100.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TaskCorrections(String assignee, String dueDate, String followUpDate, List<String> candidateUsers, List<String> candidateGroups, Integer priority) {
}
