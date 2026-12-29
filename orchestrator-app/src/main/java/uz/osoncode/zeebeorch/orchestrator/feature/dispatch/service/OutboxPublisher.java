package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uz.osoncode.zeebeorch.ledger.model.OutboxMessage;
import uz.osoncode.zeebeorch.ledger.store.OutboxStore;
import uz.osoncode.zeebeorch.orchestrator.common.tracing.JobTracing;
import uz.osoncode.zeebeorch.orchestrator.common.util.Lanes;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.config.JobFlowProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteApi;
import uz.osoncode.zeebeorch.orchestrator.integration.broker.client.BrokerProducers;
import uz.osoncode.zeebeorch.transport.adapter.Destination;
import uz.osoncode.zeebeorch.transport.adapter.PublishReceipt;
import uz.osoncode.zeebeorch.transport.envelope.EnvelopeCodec;
import uz.osoncode.zeebeorch.transport.envelope.JobEnvelope;

/** Sends stored messages to their brokers. */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutboxPublisher {

    private static final int SHADOW_ATTEMPTS = 5;

    private final OutboxStore outbox;
    private final BrokerProducers brokers;
    private final RouteApi routes;
    private final FlowSignals signals;
    private final JobFlowProperties properties;
    private final JobTracing tracing;
    private final MeterRegistry metrics;
    private final EnvelopeCodec codec = new EnvelopeCodec();
    private final Lanes brokersAtWork = new Lanes();

    /** Starts sending what is due. @return how many messages that is. */
    public int publishDue() {
        List<OutboxMessage> due = outbox.take(properties.batch(), properties.publishTimeout().multipliedBy(3), brokersAtWork.busy());
        brokersAtWork.start(due, OutboxMessage::transport, this::publishAll, signals.getOutbox());
        return due.size();
    }

    @PreDestroy
    void close() {
        brokersAtWork.close();
    }

    /** Finishes on this thread. A broker calls back on its own thread, which would wait for itself when it is asked to restore a queue. */
    private void publishAll(List<OutboxMessage> messages) {
        List<Sending> sent = messages.stream().map(message -> new Sending(message, publish(message))).toList();
        sent.stream().filter(sending -> !finish(sending)).map(Sending::message).collect(Collectors.toMap(OutboxMessage::destination, Function.identity(), (one, same) -> one)).values()
                .forEach(this::restoreDestination);
    }

    /** A message on its way to the broker. */
    private record Sending(OutboxMessage message, CompletableFuture<PublishReceipt> receipt) {
    }

    private CompletableFuture<PublishReceipt> publish(OutboxMessage message) {
        Timer.Sample sample = Timer.start(metrics);
        try {
            JobEnvelope envelope = codec.decode(message.envelopeJson().getBytes(StandardCharsets.UTF_8));
            Destination destination = new Destination(message.destination(), null);
            return tracing.inTraceOf(envelope.traceparent(), "publish job", Map.of("messaging.system", message.transport(), "zeebe_orch.dispatch_id", envelope.dispatchId().toString()),
                            () -> brokers.get(message.transport()).publish(destination, codec.encode(envelope)).toCompletableFuture())
                    .orTimeout(properties.publishTimeout().toMillis(), TimeUnit.MILLISECONDS)
                    .whenComplete((receipt, failure) -> sample.stop(Timer.builder("zeebe.orch.publish").tag("transport", message.transport()).tag("result", failure == null ? "ok" : "failed")
                            .publishPercentileHistogram().register(metrics)));
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    /** @return whether the broker has the message. */
    private boolean finish(Sending sending) {
        OutboxMessage message = sending.message();
        Throwable failure = sending.receipt().handle((receipt, problem) -> problem).join();
        if (failure == null) {
            outbox.published(message);
        } else if (message.dispatchId() == null && message.attempts() >= SHADOW_ATTEMPTS) {
            outbox.drop(message);
        } else {
            log.warn("could not publish a job, will try again: dispatch={}, transport={}, destination={}, attempt={}", message.dispatchId(), message.transport(), message.destination(), message.attempts(), failure);
            outbox.failed(message, String.valueOf(failure.getMessage()), Backoff.after(message.attempts()));
        }
        return failure == null;
    }

    /** The usual reason for a refusal is a topic, stream or queue that someone deleted. */
    private void restoreDestination(OutboxMessage message) {
        routes.current().pools().values().stream().filter(pool -> pool.transport().equals(message.transport()) && pool.destination().equals(message.destination())).findFirst().ifPresent(pool -> {
            try {
                brokers.get(pool.transport()).ensureDestination(new Destination(pool.destination(), pool.consumerGroup()));
            } catch (RuntimeException e) {
                log.debug("the broker is not ready yet", e);
            }
        });
    }
}
