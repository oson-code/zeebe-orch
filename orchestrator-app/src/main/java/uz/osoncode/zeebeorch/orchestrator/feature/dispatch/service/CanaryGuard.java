package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.Tags;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uz.osoncode.zeebeorch.ledger.store.DispatchLedger;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.entity.CanaryRecord;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.repository.DispatchRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.CanaryWatch;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.Guardrail;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolState;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteApi;
import uz.osoncode.zeebeorch.orchestrator.integration.broker.client.BrokerProducers;
import uz.osoncode.zeebeorch.routing.exception.InvalidRouteException;
import uz.osoncode.zeebeorch.routing.model.RouteKey;
import uz.osoncode.zeebeorch.transport.adapter.Destination;

/** Takes traffic away from a canary that does badly. Reads the ledger, so it works while monitoring is down. */
@Slf4j
@Service
public class CanaryGuard {

    private static final double BASIS_POINTS = 10_000;

    private final RouteApi routes;
    private final DispatchRepository dispatches;
    private final DispatchLedger ledger;
    private final BrokerProducers brokers;
    private final MeterRegistry metrics;
    private final MultiGauge troubles;

    public CanaryGuard(RouteApi routes, DispatchRepository dispatches, DispatchLedger ledger, BrokerProducers brokers, MeterRegistry metrics) {
        this.routes = routes;
        this.dispatches = dispatches;
        this.ledger = ledger;
        this.brokers = brokers;
        this.metrics = metrics;
        troubles = MultiGauge.builder("zeebe.orch.canary.troubles").description("Share of a canary's recent runs that went wrong, in basis points").register(metrics);
    }

    /** @return 0, so that the next look waits for its regular time. */
    public int check() {
        List<Observation> observations = routes.canaries().stream().map(this::observe).toList();
        troubles.register(observations.stream().flatMap(CanaryGuard::troublesOf).toList(), true);
        observations.forEach(this::act);
        return 0;
    }

    private Observation observe(CanaryWatch canary) {
        // so that Prometheus knows the counter before it grows for the first time
        rollbacks(canary);
        return new Observation(canary, lag(canary.pool()), dispatches.recordOf(canary.pool().id(), canary.since(), Duration.ofSeconds(canary.guardrail().windowSeconds())));
    }

    private static Stream<MultiGauge.Row<Number>> troublesOf(Observation seen) {
        CanaryRecord record = seen.record();
        return record.total() == 0 ? Stream.empty() : Stream.of(trouble(seen, "BPMN_ERROR", record.errors()), trouble(seen, "FAILED", record.fails()), trouble(seen, "LOST", record.lost()));
    }

    private static MultiGauge.Row<Number> trouble(Observation seen, String kind, long count) {
        return MultiGauge.Row.of(tags(seen.canary()).and("pool", seen.canary().pool().id().toString(), "kind", kind), count * BASIS_POINTS / seen.record().total());
    }

    private void act(Observation seen) {
        judge(seen.record(), seen.lag(), seen.canary().guardrail()).ifPresent(problem -> withdraw(seen.canary(), problem));
    }

    static Optional<String> judge(CanaryRecord record, long lag, Guardrail limits) {
        if (lag > limits.maxBrokerLag()) {
            return Optional.of(MessageFormat.format("{0} jobs wait for it, more than {1}", lag, limits.maxBrokerLag()));
        }
        if (record.total() < limits.minSamples()) {
            return Optional.empty();
        }
        return exceeds("BPMN errors", record.errors(), record.total(), limits.maxErrorBp())
                .or(() -> exceeds("failures", record.fails(), record.total(), limits.maxFailBp()))
                .or(() -> exceeds("lost or unclaimed runs", record.lost(), record.total(), limits.maxLeaseTimeoutBp()));
    }

    private static Optional<String> exceeds(String what, long count, long total, int limitBp) {
        double actual = count * BASIS_POINTS / total;
        return actual > limitBp ? Optional.of(MessageFormat.format("{0}: {1} of {2} runs, more than {3,number,#.##}%", what, count, total, limitBp / 100.0)) : Optional.empty();
    }

    private void withdraw(CanaryWatch canary, String problem) {
        try {
            routes.giveTraffic(Caller.SYSTEM, canary.routeId(), canary.pool().id(), 0, problem);
            rollbacks(canary).increment();
            log.warn("canary taken out of traffic: route={}, pool={}, problem={}", canary.routeId(), canary.pool().id(), problem);
        } catch (InvalidRouteException e) {
            log.warn("a canary does badly, but no other pool can take over: route={}, problem={}", canary.routeId(), problem);
        }
    }

    private Counter rollbacks(CanaryWatch canary) {
        return metrics.counter("zeebe.orch.canary.rollbacks", tags(canary));
    }

    private static Tags tags(CanaryWatch canary) {
        RouteKey key = canary.pool().key();
        return Tags.of("environment", key.environment(), "tenant", key.tenantId(), "job_type", key.jobType());
    }

    private long lag(PoolState pool) {
        return brokers.get(pool.transport()).lag(new Destination(pool.destination(), pool.consumerGroup())).waiting().orElseGet(() -> ledger.countUnclaimed(pool.id()));
    }

    /** How a canary does at the moment. */
    private record Observation(CanaryWatch canary, long lag, CanaryRecord record) {
    }
}
