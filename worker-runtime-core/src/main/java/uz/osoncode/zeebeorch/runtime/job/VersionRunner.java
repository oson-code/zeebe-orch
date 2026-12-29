package uz.osoncode.zeebeorch.runtime.job;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.text.MessageFormat;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.api.runtime.Assignment;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.Job;
import uz.osoncode.zeebeorch.client.JobHandler;
import uz.osoncode.zeebeorch.client.OutcomeUnknownException;
import uz.osoncode.zeebeorch.runtime.exception.SandboxKilledException;
import uz.osoncode.zeebeorch.runtime.sandbox.GuestInput;
import uz.osoncode.zeebeorch.runtime.sandbox.Sandbox;

/** Runs jobs with the code of one version. */
@Slf4j
public final class VersionRunner implements JobHandler {

    private static final int CHARACTERS_PER_KB = 1024;

    private final Assignment version;
    private final Sandbox sandbox;
    private final Redactor redactor;
    private final String secretsJson;
    private final RunnerTools tools;

    /** What all versions share. */
    public record RunnerTools(Map<String, HostOperation> operations, GuestAnswers answers, JsonMapper json, MeterRegistry metrics) {
    }

    public VersionRunner(Assignment version, Sandbox sandbox, Map<String, String> secrets, RunnerTools tools) {
        this.version = version;
        this.sandbox = sandbox;
        this.redactor = new Redactor(secrets);
        this.secretsJson = tools.json().writeValueAsString(secrets);
        this.tools = tools;
    }

    @Override
    public Answer handle(Job job) throws InterruptedException {
        Map<String, String> names = names(job);
        names.forEach(MDC::put);
        Timer.Sample time = Timer.start(tools.metrics());
        String result = "ANSWERED";
        try {
            return run(job);
        } catch (SandboxKilledException e) {
            result = MessageFormat.format("KILLED_{0}", e.reason());
            log.warn("the code of a worker was stopped: reason={}", e.getMessage());
            throw new OutcomeUnknownException(MessageFormat.format("the code was stopped: {0}", e.getMessage()));
        } catch (InterruptedException e) {
            result = "CANCELLED";
            throw e;
        } finally {
            time.stop(tools.metrics().timer("zeebe.orch.runtime.jobs", "language", version.language().name(), "job_type", version.jobType(), "result", result));
            names.keySet().forEach(MDC::remove);
        }
    }

    private Answer run(Job job) throws InterruptedException {
        JobContext context = new JobContext(job, version, new JobLog(redactor, version.limits().outputKb() * CHARACTERS_PER_KB));
        JobCalls calls = new JobCalls(tools.operations(), context, redactor, tools.json());
        return tools.answers().read(sandbox.run(new GuestInput(tools.json().writeValueAsString(GuestJob.of(job)), secretsJson), calls), redactor);
    }

    private Map<String, String> names(Job job) {
        return Map.of("dispatchId", job.envelope().dispatchId().toString(), "jobKey", String.valueOf(job.key()), "jobType", job.type(), "tenantId", version.tenantId(),
                "worker", version.workerName(), "version", String.valueOf(version.versionNumber()));
    }
}
