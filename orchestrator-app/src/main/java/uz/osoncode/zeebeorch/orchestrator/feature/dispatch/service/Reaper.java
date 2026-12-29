package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uz.osoncode.zeebeorch.ledger.store.RecoveryStore;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.config.JobFlowProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.api.WorkerApi;

/** Acts on everything that ran out of time. */
@Slf4j
@Service
public class Reaper {

    private static final String UNCLAIMED = "UNCLAIMED";
    private static final String SUSPECT = "SUSPECT";
    private static final String WORKER_LOST = "WORKER_LOST";

    private final RecoveryStore recovery;
    private final WorkerApi workers;
    private final FlowSignals signals;
    private final JobFlowProperties properties;
    private final MeterRegistry metrics;

    public Reaper(RecoveryStore recovery, WorkerApi workers, FlowSignals signals, JobFlowProperties properties, MeterRegistry metrics) {
        this.recovery = recovery;
        this.workers = workers;
        this.signals = signals;
        this.properties = properties;
        this.metrics = metrics;
        // Prometheus only sees a counter grow if it was there before, and the first lost worker matters
        Stream.of(UNCLAIMED, SUSPECT, WORKER_LOST).forEach(this::counter);
    }

    /**
     * The outage check comes first: after a pause of our own, nobody is late.
     *
     * @return 0, so that the next look waits for its regular time.
     */
    public int run() {
        if (recovery.noteReaperRun(properties.maxOutage())) {
            log.warn("the orchestrator was down, so workers get their full time again");
        }
        note(UNCLAIMED, recovery.expireUnclaimed(properties.batch()));
        note(SUSPECT, recovery.suspectSilent(properties.batch()));
        note(WORKER_LOST, recovery.giveUpSilent(properties.batch()));
        workers.reconcile();
        return 0;
    }

    private void note(String event, List<UUID> runs) {
        if (!runs.isEmpty()) {
            log.info("runs ran out of time: event={}, runs={}", event, runs);
            counter(event).increment(runs.size());
            signals.getSettle().raise();
        }
    }

    private Counter counter(String event) {
        return metrics.counter("zeebe.orch.lease.events", "event", event);
    }
}
