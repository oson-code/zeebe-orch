package uz.osoncode.zeebeorch.zeebe.job;

import java.text.MessageFormat;
import java.util.Optional;
import java.util.Set;
import uz.osoncode.zeebeorch.api.answer.Completion;
import uz.osoncode.zeebeorch.api.answer.TaskListenerResult;
import uz.osoncode.zeebeorch.transport.envelope.JobKind;

/** Which answers each kind of job takes. Checked before an answer is stored, so a mistake reaches the worker at once. */
public final class AnswerRules {

    private static final Set<String> DENIABLE_EVENTS = Set.of("ASSIGNING", "UPDATING", "COMPLETING");

    private AnswerRules() {
    }

    /** @return what is wrong with completing this job this way, or empty. */
    public static Optional<String> checkCompletion(JobKind kind, String listenerEvent, Completion completion) {
        boolean hasVariables = completion.variables() != null && !completion.variables().isEmpty();
        if (completion.taskResult() != null && kind != JobKind.TASK_LISTENER) {
            return Optional.of("taskResult is only for user task listeners");
        }
        if (completion.adHocResult() != null && kind != JobKind.AD_HOC_SUB_PROCESS) {
            return Optional.of("adHocResult is only for ad-hoc sub-processes");
        }
        if (kind == JobKind.TASK_LISTENER && hasVariables) {
            return Optional.of("a user task listener cannot write variables");
        }
        return completion.taskResult() == null ? Optional.empty() : checkTaskResult(listenerEvent, completion.taskResult());
    }

    /** @return why this job cannot end in a BPMN error, or empty. */
    public static Optional<String> checkBpmnError(JobKind kind) {
        return kind == JobKind.EXECUTION_LISTENER || kind == JobKind.TASK_LISTENER
                ? Optional.of("a listener cannot throw a BPMN error; fail the job instead") : Optional.empty();
    }

    private static Optional<String> checkTaskResult(String listenerEvent, TaskListenerResult result) {
        if (result.denied() && result.corrections() != null) {
            return Optional.of("a listener either denies the change or corrects the task, not both");
        }
        if (result.denied() && !DENIABLE_EVENTS.contains(listenerEvent)) {
            return Optional.of(MessageFormat.format("a listener for {0} cannot deny", listenerEvent));
        }
        return Optional.empty();
    }
}
