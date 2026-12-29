package uz.osoncode.zeebeorch.client;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.api.lease.EffectBeginRequest;
import uz.osoncode.zeebeorch.api.lease.EffectBeginResponse;
import uz.osoncode.zeebeorch.api.lease.EffectFinishRequest;
import uz.osoncode.zeebeorch.api.lease.EffectReleaseRequest;
import uz.osoncode.zeebeorch.api.lease.JobChangeRequest;
import uz.osoncode.zeebeorch.api.lease.Lease;
import uz.osoncode.zeebeorch.transport.envelope.JobDetails;
import uz.osoncode.zeebeorch.transport.envelope.JobEnvelope;

/** A job from a Camunda process, reserved for this worker. */
public final class Job {

    private final JobEnvelope envelope;
    private final Lease lease;
    private final LeaseCalls calls;
    private final CamundaApi camunda;
    private final JsonMapper json;
    private final AtomicBoolean pointless = new AtomicBoolean();
    private final Settlement settlement;

    Job(JobEnvelope envelope, Lease lease, LeaseCalls calls, CamundaApi camunda, JsonMapper json) {
        this.envelope = envelope;
        this.lease = lease;
        this.calls = calls;
        this.camunda = camunda;
        this.json = json;
        this.settlement = new Settlement(envelope, lease, calls, this::cancelled);
    }

    /**
     * Whether a step still has to be done.
     *
     * @param alreadyDone whether an earlier run did it.
     * @param result      what it stored, or null.
     */
    public record StepStart(boolean alreadyDone, Object result) {
    }

    /**
     * A step with an effect outside of the process.
     *
     * @param <T> its result.
     */
    @FunctionalInterface
    public interface Step<T> {

        /**
         * @return the result. It is stored as JSON.
         * @throws StepNotDoneException when the step certainly did not happen and may be tried again.
         * @throws Exception            for any other failure. It is then unknown whether the step happened.
         */
        T run() throws Exception;
    }

    /** @return the key that stays the same for every run of this job. Pass it to payment providers and other systems. */
    public String idempotencyKey() {
        return envelope.idempotencyKey();
    }

    /** @return the BPMN job type. */
    public String type() {
        return envelope.jobType();
    }

    /** @return the key of the job in Zeebe. */
    public long key() {
        return envelope.jobKey();
    }

    /** @return 1 for the first run of this job. */
    public int attempt() {
        return envelope.attempt();
    }

    /** @return the BPMN custom headers. */
    public Map<String, String> headers() {
        return envelope.headers();
    }

    /** @return the process variables. */
    public Map<String, Object> variables() {
        return envelope.variables();
    }

    /**
     * @param type a class or record with one property per variable.
     * @param <T>  the type.
     * @return the process variables in that form.
     */
    public <T> T variables(Class<T> type) {
        return json.convertValue(envelope.variables(), type);
    }

    /**
     * @param name the name of a process variable.
     * @param type its type.
     * @param <T>  its type.
     * @return its value, or null when there is none.
     */
    public <T> T variable(String name, Class<T> type) {
        return json.convertValue(envelope.variables().get(name), type);
    }

    /** @return everything Zeebe says about the job, such as its process instance and element. */
    public JobDetails details() {
        return envelope.job();
    }

    /** @return the message as it was received. */
    public JobEnvelope envelope() {
        return envelope;
    }

    /** @return whether to stop, because the process was cancelled or the job was given to someone else. */
    public boolean cancelled() {
        return pointless.get();
    }

    /**
     * Answers the job now, from any thread. A handler that returned {@link Answer#later()} needs this; every other handler
     * just returns its answer.
     *
     * <p>A job has one answer. What the handler returns or throws after this call is ignored.
     *
     * @param answer the answer.
     * @return completes when the orchestrator has the answer. It fails with a {@link RefusedException} when the answer was
     *         refused, and with a {@link java.util.concurrent.CancellationException} when nobody waits for it any more.
     * @throws IllegalStateException when the job has an answer already.
     */
    public CompletableFuture<Void> answer(Answer answer) {
        return settlement.sendAside(answer);
    }

    /** @return whether {@link #answer} was called, or the answer of the handler is on its way. */
    public boolean answered() {
        return settlement.taken();
    }

    /** @return Camunda's REST API, reached through the orchestrator. */
    public CamundaApi camunda() {
        return camunda;
    }

    /**
     * Does a step that must happen once, such as charging a card. When the job is run again, a finished step is skipped and
     * its stored result returned.
     *
     * @param name unique within the job, and the same in every run.
     * @param type the type of the result; {@code Void.class} when there is none.
     * @param step the step.
     * @param <T>  the type of the result.
     * @return the result, new or stored.
     * @throws StepInDoubtException when an earlier run started the step and nobody knows whether it happened.
     * @throws Exception            what the step throws.
     */
    public <T> T once(String name, Class<T> type, Step<T> step) throws Exception {
        StepStart start = beginStep(name);
        return start.alreadyDone() ? json.convertValue(start.result(), type) : run(name, step);
    }

    /**
     * The first part of {@link #once}, for code that cannot pass the step as a function. When the step is not done yet, do it and
     * call {@link #finishStep}.
     *
     * @param name unique within the job, and the same in every run.
     * @return whether an earlier run did it, with its result.
     * @throws StepInDoubtException when an earlier run started the step and nobody knows whether it happened.
     */
    public StepStart beginStep(String name) {
        // one token for all repetitions of this call, so that a lost answer doesn't look like an earlier run
        String token = UUID.randomUUID().toString();
        EffectBeginResponse begin = Patience.call("begin step", this::worthwhile, () -> calls.beginStep(envelope.dispatchId(), name, new EffectBeginRequest(lease, token)));
        return switch (begin.status()) {
            case PROCEED -> new StepStart(false, null);
            case ALREADY_DONE -> new StepStart(true, begin.result());
            case IN_DOUBT -> throw new StepInDoubtException(name);
        };
    }

    /**
     * Stores the result of a step that {@link #beginStep} started.
     *
     * @param name   the step.
     * @param result its result, which a later run gets back; or null.
     */
    public void finishStep(String name, Object result) {
        repeat("finish step", () -> calls.finishStep(envelope.dispatchId(), name, new EffectFinishRequest(lease, result)));
    }

    /**
     * Says that a started step certainly did not happen, so that a later run may try it again.
     *
     * @param name the step.
     */
    public void releaseStep(String name) {
        repeat("release step", () -> calls.releaseStep(envelope.dispatchId(), name, new EffectReleaseRequest(lease)));
    }

    /**
     * Changes the job in Zeebe.
     *
     * @param retries  retries left, or null.
     * @param priority a new priority, or null.
     */
    public void change(Integer retries, Integer priority) {
        calls.change(envelope.dispatchId(), new JobChangeRequest(lease, retries, priority, null));
    }

    void markPointless() {
        pointless.set(true);
    }

    Lease lease() {
        return lease;
    }

    Settlement settlement() {
        return settlement;
    }

    private boolean worthwhile() {
        return !cancelled();
    }

    private <T> T run(String name, Step<T> step) throws Exception {
        T result;
        try {
            result = step.run();
        } catch (StepNotDoneException e) {
            releaseStep(name);
            throw e;
        }
        finishStep(name, result);
        return result;
    }

    private void repeat(String what, Runnable call) {
        Patience.call(what, this::worthwhile, () -> {
            call.run();
            return null;
        });
    }
}
