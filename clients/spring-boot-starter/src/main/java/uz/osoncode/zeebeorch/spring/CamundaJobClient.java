package uz.osoncode.zeebeorch.spring;

import io.camunda.client.api.command.ActivateJobsCommandStep1;
import io.camunda.client.api.command.CompleteJobCommandStep1;
import io.camunda.client.api.command.FailJobCommandStep1;
import io.camunda.client.api.command.StreamJobsCommandStep1;
import io.camunda.client.api.command.ThrowErrorCommandStep1;
import io.camunda.client.api.response.ActivatedJob;
import io.camunda.client.api.worker.JobClient;
import java.text.MessageFormat;
import uz.osoncode.zeebeorch.client.Job;

/** Camunda's client for one job. Its commands go to the orchestrator as the answer of this job. */
final class CamundaJobClient implements JobClient {

    private static final String TAKEN_BY_ZEEBE_ORCH = "only zeebe-orch takes jobs from Zeebe. Mark a method with @ZeebeOrchWorker instead";

    private final Job job;
    private final Values values;

    CamundaJobClient(Job job, Values values) {
        this.job = job;
        this.values = values;
    }

    @Override
    public CompleteJobCommandStep1 newCompleteCommand(long jobKey) {
        requireOwn(jobKey);
        return new CamundaCompleteCommand(job, values);
    }

    @Override
    public CompleteJobCommandStep1 newCompleteCommand(ActivatedJob activated) {
        return newCompleteCommand(activated.getKey());
    }

    @Override
    public FailJobCommandStep1 newFailCommand(long jobKey) {
        requireOwn(jobKey);
        return new CamundaFailCommand(job, values);
    }

    @Override
    public FailJobCommandStep1 newFailCommand(ActivatedJob activated) {
        return newFailCommand(activated.getKey());
    }

    @Override
    public ThrowErrorCommandStep1 newThrowErrorCommand(long jobKey) {
        requireOwn(jobKey);
        return new CamundaErrorCommand(job, values);
    }

    @Override
    public ThrowErrorCommandStep1 newThrowErrorCommand(ActivatedJob activated) {
        return newThrowErrorCommand(activated.getKey());
    }

    @Override
    public ActivateJobsCommandStep1 newActivateJobsCommand() {
        throw new UnsupportedOperationException(TAKEN_BY_ZEEBE_ORCH);
    }

    @Override
    public StreamJobsCommandStep1 newStreamJobsCommand() {
        throw new UnsupportedOperationException(TAKEN_BY_ZEEBE_ORCH);
    }

    private void requireOwn(long jobKey) {
        if (jobKey != job.key()) {
            throw new IllegalArgumentException(MessageFormat.format("this client belongs to the job {0} and cannot answer the job {1}", String.valueOf(job.key()), String.valueOf(jobKey)));
        }
    }
}
