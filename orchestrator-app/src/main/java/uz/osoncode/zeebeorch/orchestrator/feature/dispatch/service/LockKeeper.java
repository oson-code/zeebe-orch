package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uz.osoncode.zeebeorch.ledger.model.LockRenewal;
import uz.osoncode.zeebeorch.ledger.store.RecoveryStore;
import uz.osoncode.zeebeorch.orchestrator.common.util.Lanes;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.config.JobFlowProperties;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.client.CamundaEnvironments;
import uz.osoncode.zeebeorch.zeebe.job.SettleReply;

/** Keeps Zeebe from offering jobs again while they wait or run, and notices when their process was cancelled. */
@Slf4j
@Service
@RequiredArgsConstructor
public class LockKeeper {

    private static final Duration HIDE = Duration.ofSeconds(20);

    private final RecoveryStore recovery;
    private final CamundaEnvironments environments;
    private final FlowSignals signals;
    private final JobFlowProperties properties;
    private final MeterRegistry metrics;
    private final Lanes clustersAtWork = new Lanes();

    /** Starts extending what is due. @return how many locks that is. */
    public int extendDue() {
        List<LockRenewal> due = recovery.takeLocksToRenew(properties.batch(), HIDE, properties.cancelCheck(), clustersAtWork.busy());
        clustersAtWork.start(due, renewal -> renewal.job().environment(), this::extendAll, signals.getLocks());
        return due.size();
    }

    @PreDestroy
    void close() {
        clustersAtWork.close();
    }

    private void extendAll(List<LockRenewal> renewals) {
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            renewals.forEach(renewal -> threads.submit(() -> extend(renewal)));
        }
    }

    private void extend(LockRenewal renewal) {
        try {
            SettleReply reply = environments.jobs(renewal.job().environment()).renewLock(renewal);
            recovery.lockRenewed(renewal, reply.outcome(), properties.cancelCheck());
            metrics.counter("zeebe.orch.lock.renewals", "outcome", reply.outcome().name()).increment();
        } catch (RuntimeException e) {
            // the lock becomes due again by itself
            log.error("could not extend a Zeebe lock: dispatch={}", renewal.dispatchId(), e);
        }
    }
}
