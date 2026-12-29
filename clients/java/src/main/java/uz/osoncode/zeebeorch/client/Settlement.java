package uz.osoncode.zeebeorch.client;

import io.opentelemetry.context.Context;
import java.text.MessageFormat;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import uz.osoncode.zeebeorch.api.answer.Failure;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.api.lease.Lease;
import uz.osoncode.zeebeorch.transport.envelope.JobEnvelope;

/** Sends the one answer of a job, whichever thread has it. */
final class Settlement {

    private static final Logger log = LoggerFactory.getLogger(Settlement.class);
    /** Refusals after which there is nothing left to say: someone else has the job, or it is over. */
    static final Set<ErrorCode> NOT_OURS = Set.of(ErrorCode.ALREADY_CLAIMED, ErrorCode.STALE_LEASE, ErrorCode.NOT_FOUND, ErrorCode.ALREADY_SETTLED);

    private final JobEnvelope envelope;
    private final Lease lease;
    private final LeaseCalls calls;
    private final BooleanSupplier cancelled;
    private final AtomicBoolean taken = new AtomicBoolean();
    private final CountDownLatch over = new CountDownLatch(1);

    Settlement(JobEnvelope envelope, Lease lease, LeaseCalls calls, BooleanSupplier cancelled) {
        this.envelope = envelope;
        this.lease = lease;
        this.calls = calls;
        this.cancelled = cancelled;
    }

    /** @return whether there is an answer, which may still be on its way. */
    boolean taken() {
        return taken.get();
    }

    /** Waits until an answer of another thread has arrived or was refused. */
    void await() throws InterruptedException {
        over.await();
    }

    /**
     * Sends the answer in the background, for as long as the orchestrator cannot be reached.
     *
     * @throws IllegalStateException when the job has an answer already.
     */
    CompletableFuture<Void> sendAside(Answer answer) {
        take();
        return CompletableFuture.runAsync(Context.current().wrap(() -> deliverLast(answer)), work -> Thread.ofVirtual().name("zeebe-orch-answer").start(work));
    }

    /**
     * Sends the answer.
     *
     * @throws IllegalStateException when the job has an answer already.
     * @throws RefusedException      when the orchestrator does not take it.
     */
    void send(Answer answer) {
        take();
        deliverLast(answer);
    }

    private void take() {
        if (!taken.compareAndSet(false, true)) {
            throw new IllegalStateException(MessageFormat.format("the job {0} has its answer already", String.valueOf(envelope.jobKey())));
        }
    }

    private void deliverLast(Answer answer) {
        try {
            if (cancelled.getAsBoolean()) {
                throw new CancellationException("the process was cancelled or the job was given to someone else, so its answer is not sent");
            }
            deliver(answer);
        } catch (RefusedException e) {
            log.warn("an answer was refused: jobKey={}, code={}, reason={}", envelope.jobKey(), e.code(), e.getMessage());
            explain(e);
            throw e;
        } catch (JacksonException e) {
            log.error("the result of a job cannot be sent: jobKey={}", envelope.jobKey(), e);
            deliver(Answer.abandon(MessageFormat.format("the work is done, but its result cannot be sent as JSON: {0}", e.getOriginalMessage())));
            throw e;
        } finally {
            over.countDown();
        }
    }

    /** Without this the job would wait until its lease ends, and nobody would know why. */
    private void explain(RefusedException refusal) {
        if (refusal.code() == ErrorCode.ANSWER_NOT_ALLOWED) {
            deliver(Answer.fail(new Failure(0, null, refusal.getMessage(), null)));
        } else if (refusal.code() == null || !NOT_OURS.contains(refusal.code())) {
            deliver(Answer.abandon(MessageFormat.format("the work is done, but its answer was refused: {0}", refusal.getMessage())));
        }
    }

    private void deliver(Answer answer) {
        Patience.call("answer", () -> !cancelled.getAsBoolean(), () -> {
            answer.send(calls, envelope.dispatchId(), lease);
            return null;
        });
    }
}
