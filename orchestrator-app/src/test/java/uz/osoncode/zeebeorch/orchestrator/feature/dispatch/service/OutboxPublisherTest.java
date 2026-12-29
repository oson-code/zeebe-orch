package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import uz.osoncode.zeebeorch.ledger.model.OutboxMessage;
import uz.osoncode.zeebeorch.ledger.store.OutboxStore;
import uz.osoncode.zeebeorch.orchestrator.common.tracing.JobTracing;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.config.JobFlowProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolState;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteApi;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RoutingState;
import uz.osoncode.zeebeorch.orchestrator.integration.broker.client.BrokerProducers;
import uz.osoncode.zeebeorch.routing.model.RoutingSnapshot;
import uz.osoncode.zeebeorch.transport.adapter.BrokerLag;
import uz.osoncode.zeebeorch.transport.adapter.Destination;
import uz.osoncode.zeebeorch.transport.adapter.OutboundMessage;
import uz.osoncode.zeebeorch.transport.adapter.ProducerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.PublishReceipt;
import uz.osoncode.zeebeorch.transport.envelope.DeliveryMode;
import uz.osoncode.zeebeorch.transport.envelope.EnvelopeCodec;
import uz.osoncode.zeebeorch.transport.envelope.JobDetails;
import uz.osoncode.zeebeorch.transport.envelope.JobEnvelope;
import uz.osoncode.zeebeorch.transport.envelope.JobKind;

@Timeout(30)
class OutboxPublisherTest {

    private static final Duration PUBLISH_TIMEOUT = Duration.ofSeconds(5);

    private final OutboxStore outbox = mock(OutboxStore.class);
    private final BrokerProducers brokers = mock(BrokerProducers.class);
    private final RouteApi routes = mock(RouteApi.class);
    private final JobTracing tracing = mock(JobTracing.class);
    private final FlowSignals signals = new FlowSignals();
    private final JobFlowProperties properties = new JobFlowProperties(100, 50, 50, Duration.ofSeconds(15), Duration.ofSeconds(30), PUBLISH_TIMEOUT, Duration.ofDays(30), Duration.ofDays(365));
    private final OutboxPublisher publisher = new OutboxPublisher(outbox, brokers, routes, signals, properties, tracing, new SimpleMeterRegistry());
    private final OneThreadBroker broker = new OneThreadBroker();

    @BeforeEach
    void connect() {
        when(tracing.inTraceOf(any(), any(), any(), any())).thenAnswer(call -> call.<Supplier<Object>>getArgument(3).get());
        PoolState pool = new PoolState(UUID.randomUUID(), null, null, null, null, "slow", "jobs", "workers", null, List.of());
        when(routes.current()).thenReturn(new RoutingState(RoutingSnapshot.EMPTY, List.of(), Map.of(), Map.of(pool.id(), pool)));
        when(brokers.get("slow")).thenReturn(broker);
    }

    @AfterEach
    void disconnect() {
        publisher.close();
        broker.close();
    }

    /** ActiveMQ reports a refusal on the thread that also creates queues. */
    @Test
    void shouldRestoreTheQueue_whenTheBrokerReportsOnItsOnlyThread() {
        OutboxMessage message = message("slow");
        when(outbox.take(anyInt(), any(), any())).thenReturn(List.of(message));

        assertThat(publisher.publishDue()).isEqualTo(1);

        verify(outbox, timeout(PUBLISH_TIMEOUT.toMillis())).failed(eq(message), any(), any());
        assertThat(broker.restored).succeedsWithin(PUBLISH_TIMEOUT).isEqualTo("jobs");
    }

    @Test
    void shouldFetchNothingForABroker_thatIsStillAtWork() {
        ProducerAdapter hanging = mock(ProducerAdapter.class);
        when(hanging.publish(any(), any())).thenReturn(new CompletableFuture<>());
        when(brokers.get("hanging")).thenReturn(hanging);
        when(outbox.take(anyInt(), any(), eq(Set.of()))).thenReturn(List.of(message("hanging")));

        publisher.publishDue();
        publisher.publishDue();

        verify(outbox).take(anyInt(), any(), eq(Set.of("hanging")));
    }

    private static OutboxMessage message(String transport) {
        UUID id = UUID.randomUUID();
        JobDetails details = new JobDetails(JobKind.BPMN_ELEMENT, null, 7, null, "order", 5, 1, "charge", 6, 3, 0, List.of(), null, "default", null, List.of());
        JobEnvelope envelope = new JobEnvelope(JobEnvelope.SPEC_VERSION, DeliveryMode.ACTIVE, id, "token", 1, 1, "key", "default", "<default>", "charge", 5, Instant.now(), null, details, null, null,
                Map.of(), Map.of());
        return new OutboxMessage(UUID.randomUUID(), id, transport, "jobs", new String(new EnvelopeCodec().encode(envelope).body(), StandardCharsets.UTF_8), 1);
    }

    /** Refuses every message, and does everything on one thread. */
    private static final class OneThreadBroker implements ProducerAdapter {

        private final ExecutorService thread = Executors.newSingleThreadExecutor();
        private final CompletableFuture<String> restored = new CompletableFuture<>();

        @Override
        public String transport() {
            return "slow";
        }

        @Override
        public void ensureDestination(Destination destination) {
            CompletableFuture.runAsync(() -> { }, thread).join();
            restored.complete(destination.name());
        }

        @Override
        public CompletionStage<PublishReceipt> publish(Destination destination, OutboundMessage message) {
            return CompletableFuture.supplyAsync(() -> {
                throw new IllegalStateException("no such queue");
            }, CompletableFuture.delayedExecutor(50, java.util.concurrent.TimeUnit.MILLISECONDS, thread));
        }

        @Override
        public BrokerLag lag(Destination destination) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean healthy() {
            return true;
        }

        @Override
        public void close() {
            thread.shutdownNow();
        }
    }
}
