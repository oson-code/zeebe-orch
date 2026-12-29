package uz.osoncode.zeebeorch.client;

import java.util.Map;
import java.util.UUID;
import uz.osoncode.zeebeorch.api.answer.BusinessError;
import uz.osoncode.zeebeorch.api.answer.Completion;
import uz.osoncode.zeebeorch.api.answer.Failure;
import uz.osoncode.zeebeorch.api.answer.TaskCorrections;
import uz.osoncode.zeebeorch.api.answer.TaskListenerResult;
import uz.osoncode.zeebeorch.api.lease.AbandonRequest;
import uz.osoncode.zeebeorch.api.lease.BpmnErrorRequest;
import uz.osoncode.zeebeorch.api.lease.CompleteRequest;
import uz.osoncode.zeebeorch.api.lease.FailRequest;
import uz.osoncode.zeebeorch.api.lease.Lease;

/** What to tell Zeebe about a job. */
public final class Answer {

    /** Sends an answer. Each kind of answer goes to its own address. */
    @FunctionalInterface
    interface Sender {

        void send(LeaseCalls calls, UUID dispatchId, Lease lease);
    }

    /** Stands for an answer that comes through {@link Job#answer}. */
    static final Answer LATER = new Answer((calls, id, lease) -> {
        throw new IllegalArgumentException("Answer.later() can only be returned by a handler");
    });

    private final Sender sender;

    private Answer(Sender sender) {
        this.sender = sender;
    }

    /** @return an answer that finishes the job. */
    public static Answer complete() {
        return complete(Map.of());
    }

    /**
     * @param variables variables to write to the process.
     * @return an answer that finishes the job.
     */
    public static Answer complete(Map<String, Object> variables) {
        return complete(Completion.of(variables));
    }

    /**
     * @param completion the full form, for user task listeners and ad-hoc sub-processes.
     * @return an answer that finishes the job.
     */
    public static Answer complete(Completion completion) {
        return new Answer((calls, id, lease) -> calls.complete(id, new CompleteRequest(lease, completion)));
    }

    /**
     * @param reason why a user task listener refuses the change.
     * @return an answer that refuses it.
     */
    public static Answer deny(String reason) {
        return complete(new Completion(null, null, new TaskListenerResult(true, reason, null), null));
    }

    /**
     * @param corrections changes a user task listener makes to the task.
     * @return an answer that accepts the task with these changes.
     */
    public static Answer correct(TaskCorrections corrections) {
        return complete(new Completion(null, null, new TaskListenerResult(false, null, corrections), null));
    }

    /**
     * @param reason shown in Operate.
     * @return an answer that reports a technical failure and uses up one retry.
     */
    public static Answer fail(String reason) {
        return fail(new Failure(null, null, reason, null));
    }

    /**
     * @param failure the full form, with retries and a pause.
     * @return an answer that reports a technical failure.
     */
    public static Answer fail(Failure failure) {
        return new Answer((calls, id, lease) -> calls.fail(id, new FailRequest(lease, failure)));
    }

    /**
     * @param error the error for an error event of the process.
     * @return an answer that ends the job in it.
     */
    public static Answer error(BusinessError error) {
        return new Answer((calls, id, lease) -> calls.bpmnError(id, new BpmnErrorRequest(lease, error)));
    }

    /**
     * For work that goes on after the handler returned, such as a call that answers through a listener. The job stays
     * reserved, and counts as one of the jobs worked on at once, until {@link Job#answer} is called. There is no time limit:
     * see to it that every way the work can end calls it.
     *
     * @return what the handler returns then.
     */
    public static Answer later() {
        return LATER;
    }

    static Answer abandon(String reason) {
        return new Answer((calls, id, lease) -> calls.abandon(id, new AbandonRequest(lease, reason)));
    }

    void send(LeaseCalls calls, UUID dispatchId, Lease lease) {
        sender.send(calls, dispatchId, lease);
    }
}
