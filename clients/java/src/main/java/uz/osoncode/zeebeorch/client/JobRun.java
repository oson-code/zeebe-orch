package uz.osoncode.zeebeorch.client;

import io.opentelemetry.context.Context;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import uz.osoncode.zeebeorch.api.answer.BusinessError;
import uz.osoncode.zeebeorch.api.lease.LeaseHeartbeatResponse;

/** Takes one message from claim to answer. */
final class JobRun {

    private static final Logger log = LoggerFactory.getLogger(JobRun.class);

    private final Job job;
    private final LeaseCalls calls;
    private final JobHandler handler;
    private final Thread thread = Thread.currentThread();
    private final Object interrupting = new Object();
    private boolean handling;

    JobRun(Job job, LeaseCalls calls, JobHandler handler) {
        this.job = job;
        this.calls = calls;
        this.handler = handler;
    }

    /** @param confirm tells the broker to forget the message. */
    void run(Runnable confirm) {
        boolean claimed = claim();
        // from here on the lease protects the job, not the broker
        forget(confirm);
        if (claimed) {
            work();
        }
    }

    private boolean claim() {
        Instant claimBy = job.envelope().lease().claimBy();
        try {
            LeaseHeartbeatResponse lease = Patience.call("claim", () -> Instant.now().isBefore(claimBy), this::heartbeat);
            return !lease.cancelRequested();
        } catch (RefusedException e) {
            if (e.code() == null || !Settlement.NOT_OURS.contains(e.code())) {
                throw e;
            }
            log.debug("skipping a message: jobType={}, dispatch={}, reason={}", job.type(), job.envelope().dispatchId(), e.code());
            return false;
        }
    }

    private LeaseHeartbeatResponse heartbeat() {
        return calls.heartbeat(job.envelope().dispatchId(), job.lease());
    }

    private void work() {
        // heartbeats go on until the answer has arrived, however long that takes
        Thread heartbeats = Thread.ofVirtual().name("zeebe-orch-lease").start(Context.current().wrap(this::keepLease));
        try {
            Answer answer = handle();
            if (job.answered()) {
                awaitAnswer();
            } else if (answer != null) {
                send(answer);
            }
        } finally {
            heartbeats.interrupt();
        }
    }

    /** @return the answer, or null when nobody waits for one. */
    private Answer handle() {
        try {
            setHandling(true);
            Answer answer = handler.handle(job);
            if (answer == Answer.LATER) {
                return awaitLater();
            }
            return answer == null ? Answer.complete() : answer;
        } catch (BpmnError e) {
            return Answer.error(new BusinessError(e.code(), e.getMessage(), e.variables()));
        } catch (StepInDoubtException e) {
            log.warn("the job is held for a person: jobKey={}, reason={}", job.key(), e.getMessage());
            return null;
        } catch (OutcomeUnknownException e) {
            log.warn("nobody knows what happened to the job: jobKey={}, reason={}", job.key(), e.getMessage());
            return Answer.abandon(e.getMessage());
        } catch (Exception e) {
            log.warn("a handler failed: jobType={}, jobKey={}", job.type(), job.key(), e);
            return Answer.fail(e.toString());
        } catch (Error e) {
            // such as a missing class. It can strike anywhere, so nobody knows how far the handler got
            log.error("a handler broke: jobType={}, jobKey={}", job.type(), job.key(), e);
            return Answer.abandon(e.toString());
        } finally {
            setHandling(false);
            // an interrupt was meant for the handler, not for sending the answer
            Thread.interrupted();
        }
    }

    /** @return null, because the answer goes its own way; or what to say when none can come any more. */
    private Answer awaitLater() {
        try {
            job.settlement().await();
            return null;
        } catch (InterruptedException e) {
            // the work goes on somewhere, so nobody knows how far it gets
            return Answer.abandon("the worker was stopped before the answer came");
        }
    }

    private void send(Answer answer) {
        if (job.cancelled()) {
            log.info("the job was cancelled or given to someone else, so its answer is not sent: jobKey={}", job.key());
            return;
        }
        try {
            job.settlement().send(answer);
        } catch (RefusedException | JacksonException e) {
            log.debug("the answer did not arrive as it was, see above: jobKey={}", job.key());
        } catch (IllegalStateException e) {
            log.info("the answer of the handler is not sent: jobKey={}, reason={}", job.key(), e.getMessage());
            awaitAnswer();
        }
    }

    /** Another thread has the answer. The lease must last until it has arrived. */
    private void awaitAnswer() {
        try {
            job.settlement().await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void keepLease() {
        try {
            while (!job.cancelled()) {
                Thread.sleep(Duration.ofSeconds(job.envelope().lease().heartbeatSeconds()));
                extendLease();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void extendLease() {
        try {
            if (heartbeat().cancelRequested()) {
                stopWork("the process was cancelled");
            }
        } catch (UnreachableException e) {
            // the orchestrator gives everybody their full time again after an outage
            log.warn("a lease heartbeat got no answer: jobKey={}, reason={}", job.key(), e.getMessage());
        } catch (RefusedException e) {
            if (e.code() != null && Settlement.NOT_OURS.contains(e.code())) {
                stopWork(e.getMessage());
            } else {
                log.warn("a lease heartbeat was refused: jobKey={}, reason={}", job.key(), e.getMessage());
            }
        }
    }

    private void stopWork(String reason) {
        log.warn("stopping work on a job: jobKey={}, reason={}", job.key(), reason);
        job.markPointless();
        synchronized (interrupting) {
            if (handling) {
                thread.interrupt();
            }
        }
    }

    private void setHandling(boolean value) {
        synchronized (interrupting) {
            handling = value;
        }
    }

    private void forget(Runnable confirm) {
        try {
            confirm.run();
        } catch (RuntimeException e) {
            // it comes again and is then refused, because the job is claimed
            log.warn("could not confirm a message to the broker: dispatch={}, reason={}", job.envelope().dispatchId(), e.toString());
        }
    }
}
