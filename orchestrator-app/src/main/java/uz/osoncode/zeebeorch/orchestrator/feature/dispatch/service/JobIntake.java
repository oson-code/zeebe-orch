package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service;

import io.micrometer.core.instrument.MeterRegistry;
import java.text.MessageFormat;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import uz.osoncode.zeebeorch.ledger.enums.OfferResult;
import uz.osoncode.zeebeorch.ledger.model.Offer;
import uz.osoncode.zeebeorch.ledger.model.OfferedJob;
import uz.osoncode.zeebeorch.ledger.store.DispatchLedger;
import uz.osoncode.zeebeorch.ledger.store.RecoveryStore;
import uz.osoncode.zeebeorch.orchestrator.common.exception.UnstorableValue;
import uz.osoncode.zeebeorch.orchestrator.common.tracing.JobTracing;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.mapper.JobMapper;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteApi;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteSettings;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RoutingState;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.client.CamundaEnvironments;
import uz.osoncode.zeebeorch.routing.match.RouteMatcher;
import uz.osoncode.zeebeorch.routing.model.RoutingDecision;
import uz.osoncode.zeebeorch.zeebe.job.JobSink;
import uz.osoncode.zeebeorch.zeebe.job.JobSource;
import uz.osoncode.zeebeorch.zeebe.job.PollKey;

/** Takes jobs from Zeebe, decides where they go and stores the decision. */
@Slf4j
@Service
@RequiredArgsConstructor
public class JobIntake implements JobSink {

    private static final int DECISIONS = 5;
    private static final Duration PAUSE_PER_MISS = Duration.ofSeconds(5);
    private static final int LONGEST_PAUSE_FACTOR = 12;
    private static final Duration PAUSE_WITHOUT_WORKERS = Duration.ofSeconds(30);

    private final DispatchLedger ledger;
    private final RecoveryStore recovery;
    private final RouteApi routes;
    private final JobMapper mapper;
    private final CamundaEnvironments environments;
    private final FlowSignals signals;
    private final JobTracing tracing;
    private final MeterRegistry metrics;

    @Override
    public void accept(PollKey key, OfferedJob job) {
        Map<String, String> attributes = Map.of("zeebe.job_key", String.valueOf(job.ref().jobKey()), "zeebe.job_type", job.jobType(), "zeebe.process_instance_key",
                String.valueOf(job.details().processInstanceKey()), "zeebe_orch.environment", job.ref().environment());
        tracing.inNewTrace("dispatch job", attributes, traceparent -> {
            OfferResult result = takeIn(job, traceparent);
            if (result == OfferResult.ANSWER_REDELIVERED) {
                signals.getSettle().raise();
            }
            count(job, result == null ? "NO_TARGET" : result.name());
            return result;
        });
    }

    /** @return what was done, or null when the job went back to Zeebe. */
    private OfferResult takeIn(OfferedJob job, String traceparent) {
        try {
            return ledger.attachToLiveRun(job).map(Offer::result).orElseGet(() -> dispatch(job, traceparent));
        } catch (DataIntegrityViolationException e) {
            if (!UnstorableValue.caused(e)) {
                throw e;
            }
            log.error("a job cannot be stored, so it becomes an incident: jobKey={}, jobType={}", job.ref().jobKey(), job.jobType(), e);
            environments.jobs(job.ref().environment()).raiseIncident(job, MessageFormat.format("zeebe-orch cannot store this job: {0}", UnstorableValue.MESSAGE));
            return null;
        }
    }

    @Override
    public long backlog(PollKey key) {
        return ledger.countWaiting(key.environment(), key.tenantId(), key.jobType());
    }

    /** @return what was done, or null when no pool can take the job. */
    private OfferResult dispatch(OfferedJob job, String traceparent) {
        RoutingState state = routes.current();
        for (int i = 0; i < DECISIONS; i++) {
            RoutingDecision decision = RouteMatcher.decide(state.snapshot(), mapper.toFacts(job), state::available, Instant.now());
            if (decision.poolId() == null) {
                giveBack(job, state, decision);
                return null;
            }
            OfferResult result = ledger.offer(job, mapper.toPlan(decision, state, traceparent)).result();
            if (result != OfferResult.ROUTE_CHANGED) {
                signals.getOutbox().raise();
                return result;
            }
            state = routes.refresh();
        }
        throw new IllegalStateException("the route keeps changing");
    }

    /** Pauses longer each time, and asks a person for help in the end. */
    private void giveBack(OfferedJob job, RoutingState state, RoutingDecision decision) {
        if (!PollerPlanner.plan(state).containsKey(new PollKey(job.ref().environment(), job.tenantId(), job.jobType()))) {
            // nobody asked for this job: it came along while an answer waits for its own offer, or its last worker just left
            environments.jobs(job.ref().environment()).handBack(job, "no worker is registered", PAUSE_WITHOUT_WORKERS);
            return;
        }
        int misses = recovery.countWithoutTarget(job.ref());
        int limit = decision.route() == null ? RouteSettings.DEFAULTS.maxDispatchAttempts() : state.settings().get(decision.route().id()).maxDispatchAttempts();
        JobSource source = environments.jobs(job.ref().environment());
        if (misses >= limit) {
            source.raiseIncident(job, MessageFormat.format("no worker was available in {0} attempts", misses));
            recovery.forgetWithoutTarget(job.ref());
        } else {
            source.handBack(job, "no worker is available", PAUSE_PER_MISS.multipliedBy(Math.min(misses, LONGEST_PAUSE_FACTOR)));
        }
        log.warn("no pool can take a job: jobKey={}, jobType={}, reason={}, misses={}", job.ref().jobKey(), job.jobType(), decision.reason(), misses);
    }

    private void count(OfferedJob job, String result) {
        metrics.counter("zeebe.orch.offers", "environment", job.ref().environment(), "tenant", job.tenantId(), "job_type", job.jobType(), "result", result).increment();
    }
}
