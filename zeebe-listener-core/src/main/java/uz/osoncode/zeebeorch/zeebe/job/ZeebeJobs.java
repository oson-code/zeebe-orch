package uz.osoncode.zeebeorch.zeebe.job;

import io.camunda.client.CamundaClient;
import io.camunda.client.api.command.ActivateJobsCommandStep1.ActivateJobsCommandStep3;
import io.camunda.client.api.command.CompleteAdHocSubProcessResultStep1;
import io.camunda.client.api.command.CompleteJobCommandStep1;
import io.camunda.client.api.command.CompleteJobResult;
import io.camunda.client.api.command.FailJobCommandStep1.FailJobCommandStep2;
import io.camunda.client.api.command.FinalCommandStep;
import io.camunda.client.api.command.JobChangeset;
import io.camunda.client.api.command.JobResultCorrections;
import io.camunda.client.api.command.StreamJobsCommandStep1.StreamJobsCommandStep3;
import io.camunda.client.api.command.ThrowErrorCommandStep1.ThrowErrorCommandStep2;
import io.camunda.client.api.command.UpdateJobCommandStep1.UpdateJobCommandStep2;
import io.camunda.client.api.command.UpdateTimeoutJobCommandStep1.UpdateTimeoutJobCommandStep2;
import io.camunda.client.api.search.enums.IncidentState;
import io.camunda.client.api.search.response.Incident;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.api.answer.AdHocResult;
import uz.osoncode.zeebeorch.api.answer.BusinessError;
import uz.osoncode.zeebeorch.api.answer.Completion;
import uz.osoncode.zeebeorch.api.answer.Failure;
import uz.osoncode.zeebeorch.api.answer.TaskCorrections;
import uz.osoncode.zeebeorch.api.answer.TaskListenerResult;
import uz.osoncode.zeebeorch.ledger.enums.SettleOutcome;
import uz.osoncode.zeebeorch.ledger.model.LockRenewal;
import uz.osoncode.zeebeorch.ledger.model.OfferedJob;
import uz.osoncode.zeebeorch.ledger.model.SettleTask;
import uz.osoncode.zeebeorch.zeebe.connection.CamundaEnvironment;

/** All job commands for one Camunda environment. */
public final class ZeebeJobs implements JobSource {

    private static final String WORKER_NAME = "zeebe-orch";
    private static final Duration LONG_POLL = Duration.ofSeconds(10);
    /** How many attempts look for an incident. With their growing pauses that takes about a minute. */
    private static final int SEARCHES = 8;

    private final CamundaEnvironment environment;
    private final CamundaClient client;
    private final JsonMapper json = JsonMapper.shared();

    public ZeebeJobs(CamundaEnvironment environment, CamundaClient client) {
        this.environment = environment;
        this.client = client;
    }

    @Override
    public List<OfferedJob> poll(PollKey key, PollSpec spec, int max) {
        ActivateJobsCommandStep3 command = client.newActivateJobsCommand().jobType(key.jobType()).maxJobsToActivate(max).timeout(spec.lock()).workerName(WORKER_NAME)
                .tenantId(key.tenantId()).withLease(environment.leases());
        if (!spec.fetchVariables().isEmpty()) {
            command.fetchVariables(spec.fetchVariables());
        }
        return command.requestTimeout(LONG_POLL).send().join().getJobs().stream().map(job -> JobTranslator.translate(environment.id(), job)).toList();
    }

    @Override
    public AutoCloseable stream(PollKey key, PollSpec spec, Consumer<OfferedJob> onJob, Runnable onEnd) {
        StreamJobsCommandStep3 command = client.newStreamJobsCommand().jobType(key.jobType()).consumer(job -> onJob.accept(JobTranslator.translate(environment.id(), job)))
                .timeout(spec.lock()).workerName(WORKER_NAME).tenantId(key.tenantId()).withLease(environment.leases());
        if (!spec.fetchVariables().isEmpty()) {
            command.fetchVariables(spec.fetchVariables());
        }
        var stream = command.send();
        ((CompletionStage<?>) stream).whenComplete((end, error) -> onEnd.run());
        return () -> stream.cancel(true);
    }

    @Override
    public void handBack(OfferedJob job, String reason, Duration pause) {
        attempt(fail(job.ref().jobKey(), job.nativeLeaseToken(), job.details().retries(), reason).retryBackoff(pause));
    }

    @Override
    public void raiseIncident(OfferedJob job, String reason) {
        attempt(fail(job.ref().jobKey(), job.nativeLeaseToken(), 0, reason));
    }

    /** Sends a stored command. Never throws. */
    public SettleReply settle(SettleTask task) {
        try {
            return switch (task.kind()) {
                case COMPLETE -> attempt(complete(task));
                case FAIL -> failAsAnswered(task);
                case THROW_ERROR -> attempt(throwError(task));
                case HAND_BACK -> attempt(fail(task.job().jobKey(), task.nativeLeaseToken(), task.retries(), "given back by zeebe-orch"));
                case RAISE_INCIDENT ->
                        orEarlierIncident(task, attempt(fail(task.job().jobKey(), task.nativeLeaseToken(), 0, String.valueOf(task.payload().getOrDefault("errorMessage", "held by zeebe-orch")))));
                case REOPEN -> reopen(task);
            };
        } catch (RuntimeException e) {
            return ReplyClassifier.classify(e);
        }
    }

    /**
     * Extends Zeebe's lock. Never throws. Without the lease this could extend the lock of a newer offer that got lost on its
     * way. Zeebe would then never offer the job again, and its answer could not be delivered.
     */
    public SettleReply renewLock(LockRenewal renewal) {
        UpdateTimeoutJobCommandStep2 command = client.newUpdateTimeoutCommand(renewal.job().jobKey()).timeout(renewal.zeebeTimeout());
        if (renewal.nativeLeaseToken() != null) {
            command.withJobLeaseToken(renewal.nativeLeaseToken());
        }
        return attempt(command);
    }

    /** Changes retries, priority or timeout of a job; null leaves a value as it is. Never throws. */
    public SettleReply change(long jobKey, String nativeLeaseToken, Integer retries, Integer priority, Long timeoutMs) {
        UpdateJobCommandStep2 command = client.newUpdateJobCommand(jobKey).update(new JobChangeset().setRetries(retries).setPriority(priority).setTimeout(timeoutMs));
        if (nativeLeaseToken != null) {
            command.withJobLeaseToken(nativeLeaseToken);
        }
        return attempt(command);
    }

    private CompleteJobCommandStep1 complete(SettleTask task) {
        Completion completion = json.convertValue(task.payload(), Completion.class);
        CompleteJobCommandStep1 command = client.newCompleteCommand(task.job().jobKey());
        if (task.nativeLeaseToken() != null) {
            command.withJobLeaseToken(task.nativeLeaseToken());
        }
        if (completion.variables() != null) {
            command.variables(completion.variables());
        }
        if (completion.businessId() != null) {
            command.withBusinessId(completion.businessId());
        }
        if (completion.taskResult() != null) {
            command.withResult(kind -> taskResult(kind, completion.taskResult()));
        }
        if (completion.adHocResult() != null) {
            command.withResult(kind -> adHocResult(kind.forAdHocSubProcess(), completion.adHocResult()));
        }
        return command;
    }

    private static CompleteJobResult taskResult(CompleteJobCommandStep1.CompleteJobCommandJobResultStep kind, TaskListenerResult result) {
        if (result.denied()) {
            return result.deniedReason() == null ? kind.forUserTask().deny(true) : kind.forUserTask().deny(true, result.deniedReason());
        }
        return result.corrections() == null ? kind.forUserTask() : kind.forUserTask().correct(corrections(result.corrections()));
    }

    private static JobResultCorrections corrections(TaskCorrections wanted) {
        JobResultCorrections corrections = new JobResultCorrections();
        // the client sends only the fields that were set
        apply(wanted.assignee(), corrections::assignee);
        apply(wanted.dueDate(), corrections::dueDate);
        apply(wanted.followUpDate(), corrections::followUpDate);
        apply(wanted.candidateUsers(), corrections::candidateUsers);
        apply(wanted.candidateGroups(), corrections::candidateGroups);
        apply(wanted.priority(), corrections::priority);
        return corrections;
    }

    private static <T> void apply(T value, Consumer<T> setter) {
        if (value != null) {
            setter.accept(value);
        }
    }

    private static CompleteJobResult adHocResult(CompleteAdHocSubProcessResultStep1 start, AdHocResult result) {
        CompleteAdHocSubProcessResultStep1 step = start;
        for (AdHocResult.Activation activation : result.activateElements() == null ? List.<AdHocResult.Activation>of() : result.activateElements()) {
            step = step.activateElement(activation.elementId()).variables(activation.variables() == null ? Map.of() : activation.variables());
        }
        return step.completionConditionFulfilled(result.completionConditionFulfilled()).cancelRemainingInstances(result.cancelRemainingInstances());
    }

    private SettleReply failAsAnswered(SettleTask task) {
        Failure failure = json.convertValue(task.payload(), Failure.class);
        int retries = failure.retries() == null ? Math.max(0, task.retries() - 1) : failure.retries();
        FailJobCommandStep2 command = fail(task.job().jobKey(), task.nativeLeaseToken(), retries, failure.errorMessage());
        if (failure.retryBackoffMs() != null) {
            command.retryBackoff(Duration.ofMillis(failure.retryBackoffMs()));
        }
        if (failure.variables() != null) {
            command.variables(failure.variables());
        }
        return retries == 0 ? orEarlierIncident(task, attempt(command)) : attempt(command);
    }

    /**
     * Zeebe takes no failure for a job that is in an incident. If this failure was to raise one, an earlier attempt has done it
     * and only the reply got lost.
     */
    private SettleReply orEarlierIncident(SettleTask task, SettleReply reply) {
        if (reply.outcome() != SettleOutcome.NOT_ACTIVATED) {
            return reply;
        }
        if (!activeIncidents(task).isEmpty()) {
            return SettleReply.ACCEPTED;
        }
        // Camunda's search lags behind the engine, so look again before waiting for another offer
        return task.attempts() < SEARCHES ? new SettleReply(SettleOutcome.UNAVAILABLE, reply.error()) : reply;
    }

    private List<Incident> activeIncidents(SettleTask task) {
        return client.newIncidentSearchRequest().filter(filter -> filter.jobKey(task.job().jobKey()).state(IncidentState.ACTIVE)).send().join().items();
    }

    private FailJobCommandStep2 fail(long jobKey, String nativeLeaseToken, int retries, String reason) {
        FailJobCommandStep2 command = client.newFailCommand(jobKey).retries(retries).errorMessage(reason == null ? "" : reason);
        return nativeLeaseToken == null ? command : command.withJobLeaseToken(nativeLeaseToken);
    }

    private ThrowErrorCommandStep2 throwError(SettleTask task) {
        BusinessError error = json.convertValue(task.payload(), BusinessError.class);
        ThrowErrorCommandStep2 command = client.newThrowErrorCommand(task.job().jobKey()).errorCode(error.errorCode()).errorMessage(error.errorMessage() == null ? "" : error.errorMessage());
        if (error.variables() != null) {
            command.variables(error.variables());
        }
        return task.nativeLeaseToken() == null ? command : command.withJobLeaseToken(task.nativeLeaseToken());
    }

    /**
     * Raising the retries does not end an incident, and an incident cannot end without retries, so the order matters. Without an
     * incident to resolve this stays open until Zeebe offers the job: an earlier attempt may have resolved it, or it cannot be
     * found yet, because Camunda's search lags behind the engine.
     */
    private SettleReply reopen(SettleTask task) {
        client.newUpdateRetriesCommand(task.job().jobKey()).retries(Math.max(1, task.retries())).send().join();
        List<SettleReply> replies = activeIncidents(task).stream().map(incident -> attempt(client.newResolveIncidentCommand(incident.getIncidentKey()))).toList();
        if (replies.contains(SettleReply.ACCEPTED)) {
            return SettleReply.ACCEPTED;
        }
        // what is gone here is the incident, not the job
        return new SettleReply(SettleOutcome.UNAVAILABLE, replies.isEmpty() ? "no incident is visible" : replies.getFirst().error());
    }

    private static SettleReply attempt(FinalCommandStep<?> command) {
        try {
            command.send().join();
            return SettleReply.ACCEPTED;
        } catch (RuntimeException e) {
            return ReplyClassifier.classify(e);
        }
    }
}
