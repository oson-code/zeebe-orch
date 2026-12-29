package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uz.osoncode.zeebeorch.ledger.enums.SettleOutcome;
import uz.osoncode.zeebeorch.ledger.model.SettleTask;
import uz.osoncode.zeebeorch.ledger.store.SettleStore;
import uz.osoncode.zeebeorch.orchestrator.common.tracing.JobTracing;
import uz.osoncode.zeebeorch.orchestrator.common.util.Lanes;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.api.DispatchApi;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.config.JobFlowProperties;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.client.CamundaEnvironments;
import uz.osoncode.zeebeorch.zeebe.job.SettleReply;

/** Delivers stored commands to Zeebe. */
@Slf4j
@Service
@RequiredArgsConstructor
public class Settler implements DispatchApi {

    /** Few, because there is a series for each of them and each job type. */
    private static final Duration[] JOB_TIMES = {Duration.ofMillis(100), Duration.ofMillis(300), Duration.ofSeconds(1), Duration.ofSeconds(3), Duration.ofSeconds(10), Duration.ofSeconds(30),
            Duration.ofMinutes(2), Duration.ofMinutes(10), Duration.ofHours(1), Duration.ofHours(6)};
    // longer than any Camunda call may take, or a second replica would send the same command
    private static final Duration HIDE = Duration.ofMinutes(1);

    private final SettleStore commands;
    private final CamundaEnvironments environments;
    private final FlowSignals signals;
    private final JobFlowProperties properties;
    private final JobTracing tracing;
    private final MeterRegistry metrics;
    private final Lanes clustersAtWork = new Lanes();

    @Override
    public void settleSoon() {
        signals.getSettle().raise();
    }

    /** Starts delivering what is due. @return how many commands that is. */
    public int settleDue() {
        List<SettleTask> due = commands.take(properties.batch(), HIDE, clustersAtWork.busy());
        clustersAtWork.start(due, task -> task.job().environment(), this::settleAll, signals.getSettle());
        return due.size();
    }

    @PreDestroy
    void close() {
        clustersAtWork.close();
    }

    private void settleAll(List<SettleTask> tasks) {
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            tasks.forEach(task -> threads.submit(() -> settle(task)));
        }
    }

    private void settle(SettleTask task) {
        Map<String, String> attributes = Map.of("zeebe.job_key", String.valueOf(task.job().jobKey()), "zeebe_orch.dispatch_id", task.dispatchId().toString(), "zeebe_orch.command", task.kind().name());
        try {
            tracing.inTraceOf(task.traceparent(), "settle job", attributes, () -> deliver(task));
        } catch (RuntimeException e) {
            // the command becomes due again by itself
            log.error("could not settle a job: dispatch={}", task.dispatchId(), e);
        }
    }

    private SettleReply deliver(SettleTask task) {
        SettleReply reply = send(task);
        commands.finish(task, reply.outcome(), reply.error(), Backoff.after(task.attempts()));
        measure(task, reply.outcome());
        if (reply.outcome() != SettleOutcome.ACCEPTED) {
            log.info("Zeebe did not accept a command: dispatch={}, command={}, outcome={}, attempt={}, error={}", task.dispatchId(), task.kind(), reply.outcome(), task.attempts(), reply.error());
        }
        return reply;
    }

    /** From the offer to the moment when Zeebe has the answer: what a process waits for. */
    private void measure(SettleTask task, SettleOutcome outcome) {
        if (outcome == SettleOutcome.ACCEPTED && task.kind().carriesAnswer()) {
            Timer.builder("zeebe.orch.job.time").description("From the offer of a job to its settled answer").tag("environment", task.job().environment()).tag("tenant", task.tenantId())
                    .tag("job_type", task.jobType()).tag("command", task.kind().name())
                    .serviceLevelObjectives(JOB_TIMES).register(metrics).record(task.age());
        }
    }

    private SettleReply send(SettleTask task) {
        Timer.Sample sample = Timer.start(metrics);
        SettleReply reply = environments.jobs(task.job().environment()).settle(task);
        sample.stop(Timer.builder("zeebe.orch.settle").tag("environment", task.job().environment()).tag("command", task.kind().name()).tag("outcome", reply.outcome().name())
                .publishPercentileHistogram().register(metrics));
        return reply;
    }
}
