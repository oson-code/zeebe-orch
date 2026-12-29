package uz.osoncode.zeebeorch.spring;

import io.camunda.client.api.command.CompleteUserTaskJobResultStep1;
import io.camunda.client.api.command.JobResultCorrections;
import io.camunda.client.api.command.enums.JobResultType;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.function.UnaryOperator;
import uz.osoncode.zeebeorch.api.answer.TaskCorrections;
import uz.osoncode.zeebeorch.api.answer.TaskListenerResult;

/** Records what a user task listener decides. */
final class CamundaTaskResult implements CompleteUserTaskJobResultStep1 {

    private boolean denied;
    private String reason;
    private JobResultCorrections corrections;

    /** @return what was decided. */
    TaskListenerResult result() {
        return new TaskListenerResult(denied, reason, corrections());
    }

    private TaskCorrections corrections() {
        return corrections == null ? null : new TaskCorrections(corrections.getAssignee(), corrections.getDueDate(), corrections.getFollowUpDate(), corrections.getCandidateUsers(), corrections.getCandidateGroups(),
                corrections.getPriority());
    }

    @Override
    public JobResultType getType() {
        return JobResultType.USER_TASK;
    }

    @Override
    public CompleteUserTaskJobResultStep1 deny(boolean isDenied) {
        denied = isDenied;
        return this;
    }

    @Override
    public CompleteUserTaskJobResultStep1 deny(boolean isDenied, String deniedReason) {
        return deny(isDenied).deniedReason(deniedReason);
    }

    @Override
    public CompleteUserTaskJobResultStep1 deniedReason(String deniedReason) {
        reason = deniedReason;
        return this;
    }

    @Override
    public CompleteUserTaskJobResultStep1 correct(JobResultCorrections changed) {
        corrections = changed;
        return this;
    }

    @Override
    public CompleteUserTaskJobResultStep1 correct(UnaryOperator<JobResultCorrections> change) {
        return correct(change.apply(corrections == null ? new JobResultCorrections() : corrections));
    }

    @Override
    public CompleteUserTaskJobResultStep1 correctAssignee(String assignee) {
        return correct(current -> current.assignee(assignee));
    }

    @Override
    public CompleteUserTaskJobResultStep1 correctDueDate(String dueDate) {
        return correct(current -> current.dueDate(dueDate));
    }

    @Override
    public CompleteUserTaskJobResultStep1 correctDueDate(OffsetDateTime dueDate) {
        return correct(current -> current.dueDate(dueDate));
    }

    @Override
    public CompleteUserTaskJobResultStep1 clearDueDate() {
        return correct(JobResultCorrections::clearDueDate);
    }

    @Override
    public CompleteUserTaskJobResultStep1 correctFollowUpDate(String followUpDate) {
        return correct(current -> current.followUpDate(followUpDate));
    }

    @Override
    public CompleteUserTaskJobResultStep1 correctFollowUpDate(OffsetDateTime followUpDate) {
        return correct(current -> current.followUpDate(followUpDate));
    }

    @Override
    public CompleteUserTaskJobResultStep1 clearFollowUpDate() {
        return correct(JobResultCorrections::clearFollowUpDate);
    }

    @Override
    public CompleteUserTaskJobResultStep1 correctCandidateGroups(List<String> candidateGroups) {
        return correct(current -> current.candidateGroups(candidateGroups));
    }

    @Override
    public CompleteUserTaskJobResultStep1 correctCandidateUsers(List<String> candidateUsers) {
        return correct(current -> current.candidateUsers(candidateUsers));
    }

    @Override
    public CompleteUserTaskJobResultStep1 correctPriority(Integer priority) {
        return correct(current -> current.priority(priority));
    }
}
