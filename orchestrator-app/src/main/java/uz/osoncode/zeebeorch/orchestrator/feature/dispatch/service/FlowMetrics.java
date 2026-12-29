package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.Tags;
import java.util.List;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.repository.DispatchRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolState;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteApi;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RoutingState;
import uz.osoncode.zeebeorch.orchestrator.integration.broker.client.BrokerProducers;
import uz.osoncode.zeebeorch.transport.adapter.Destination;
import uz.osoncode.zeebeorch.zeebe.poll.PollerManager;

/** Numbers that come from the database or a broker rather than from an event. Labels never hold keys or worker ids. */
@Service
public class FlowMetrics {

    private final DispatchRepository dispatches;
    private final RouteApi routes;
    private final PollerManager pollers;
    private final BrokerProducers brokers;
    private final MultiGauge unfinished;
    private final MultiGauge longRunning;
    private final MultiGauge workers;
    private final MultiGauge paused;
    private final MultiGauge weights;
    private final MultiGauge lag;
    private final MultiGauge brokerUp;
    private final AtomicReference<Double> oldestMessage = new AtomicReference<>(0.0);
    private final AtomicReference<Double> oldestCommand = new AtomicReference<>(0.0);

    public FlowMetrics(DispatchRepository dispatches, RouteApi routes, PollerManager pollers, BrokerProducers brokers, MeterRegistry registry) {
        this.dispatches = dispatches;
        this.routes = routes;
        this.pollers = pollers;
        this.brokers = brokers;
        unfinished = MultiGauge.builder("zeebe.orch.jobs").description("Unfinished runs by state").register(registry);
        longRunning = MultiGauge.builder("zeebe.orch.jobs.long.running").description("Runs that take unusually long").register(registry);
        workers = MultiGauge.builder("zeebe.orch.workers").description("Workers by state").register(registry);
        paused = MultiGauge.builder("zeebe.orch.fetching.paused").description("Job types not fetched because too many jobs wait").register(registry);
        weights = MultiGauge.builder("zeebe.orch.route.weight").description("Share of traffic in basis points").register(registry);
        lag = MultiGauge.builder("zeebe.orch.broker.lag").description("Messages waiting in the broker").register(registry);
        brokerUp = MultiGauge.builder("zeebe.orch.broker.up").description("Whether the broker answers").register(registry);
        Gauge.builder("zeebe.orch.outbox.oldest", oldestMessage::get).baseUnit("seconds").description("Age of the oldest unpublished message").register(registry);
        Gauge.builder("zeebe.orch.settle.oldest", oldestCommand::get).baseUnit("seconds").description("Age of the oldest command Zeebe has not accepted").register(registry);
    }

    /** @return 0, so that the next look waits for its regular time. */
    public int refresh() {
        unfinished.register(rows(dispatches.countUnfinished()), true);
        longRunning.register(rows(dispatches.countLongRunning()), true);
        workers.register(dispatches.countWorkers().entrySet().stream().map(entry -> MultiGauge.Row.of(Tags.of("state", entry.getKey()), entry.getValue())).toList(), true);
        paused.register(pollers.paused().stream().map(key -> MultiGauge.Row.of(Tags.of("environment", key.environment(), "tenant", key.tenantId(), "job_type", key.jobType()), 1)).toList(), true);
        oldestMessage.set(dispatches.oldestOutboxSeconds());
        oldestCommand.set(dispatches.oldestCommandSeconds());
        brokerUp.register(brokers.transports().stream().map(transport -> MultiGauge.Row.of(Tags.of("transport", transport), brokers.get(transport).healthy() ? 1 : 0)).toList(), true);
        RoutingState state = routes.current();
        weights.register(state.routes().stream().flatMap(route -> route.targets().stream().filter(target -> target.role().weighted() && state.pools().containsKey(target.poolId()))
                .map(target -> MultiGauge.Row.of(tags(state.pools().get(target.poolId())).and("role", target.role().name(), "route", route.id().toString()), target.weightBp()))).toList(), true);
        lag.register(state.pools().values().stream().filter(PoolState::available).flatMap(this::lagOf).toList(), true);
        return 0;
    }

    private Stream<MultiGauge.Row<Number>> lagOf(PoolState pool) {
        OptionalLong waiting = brokers.get(pool.transport()).lag(new Destination(pool.destination(), pool.consumerGroup())).waiting();
        return waiting.isPresent() ? Stream.of(MultiGauge.Row.of(tags(pool), waiting.getAsLong())) : Stream.empty();
    }

    private static Tags tags(PoolState pool) {
        return Tags.of("environment", pool.key().environment(), "tenant", pool.key().tenantId(), "job_type", pool.key().jobType(), "pool", pool.id().toString(), "transport", pool.transport());
    }

    private static List<MultiGauge.Row<?>> rows(List<DispatchRepository.Count> counts) {
        return counts.stream().<MultiGauge.Row<?>>map(count -> MultiGauge.Row.of(Tags.of("environment", count.environment(), "tenant", count.tenantId(), "job_type", count.jobType(), "state", count.state()), count.value())).toList();
    }
}
