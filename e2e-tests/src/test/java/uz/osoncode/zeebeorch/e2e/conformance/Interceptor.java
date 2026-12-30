package uz.osoncode.zeebeorch.e2e.conformance;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.orchestrator.support.Api;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.transport.adapter.ConsumerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.Destination;
import uz.osoncode.zeebeorch.transport.adapter.OutboundMessage;
import uz.osoncode.zeebeorch.transport.adapter.ProducerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.Subscription;
import uz.osoncode.zeebeorch.transport.adapter.TransportFactory;
import uz.osoncode.zeebeorch.transport.adapter.TransportRegistry;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;

/** Takes the messages of a job type before any worker gets them. */
final class Interceptor implements AutoCloseable {

    private final BlockingQueue<OutboundMessage> messages = new LinkedBlockingQueue<>();
    private final Destination destination;
    private final ProducerAdapter producer;
    private final ConsumerAdapter consumer;
    private final Subscription subscription;

    Interceptor(Brokers.Broker broker, String jobType) {
        Map<String, Object> request = Map.of("workerId", MessageFormat.format("interceptor-{0}", jobType), "environment", "default", "tenantId", "<default>", "jobTypes", List.of(Map.of("jobType", jobType)));
        Api.Answer answer = Orchestrator.anonymous().withToken(Orchestrator.admin().createToken("WORKER")).post("/v1/workers/register", request);
        assertThat(answer.status()).as(String.valueOf(answer.body())).isEqualTo(200);
        JsonNode channel = answer.body().get("subscriptions").get(0);
        destination = new Destination(channel.get("destination").asString(), channel.get("consumerGroup").asString());
        TransportFactory transport = TransportRegistry.discover().get(broker.transport());
        TransportSettings settings = new TransportSettings(broker.uri(), broker.options());
        producer = transport.createProducer(settings);
        consumer = transport.createConsumer(settings);
        subscription = consumer.subscribe(destination, "interceptor", 1, (message, confirm) -> {
            messages.add(new OutboundMessage("copy", message.body(), message.headers(), 0));
            confirm.run();
        });
    }

    /** @return the next message. After that, messages go to the real workers. */
    OutboundMessage take() throws InterruptedException {
        OutboundMessage message = messages.poll(30, TimeUnit.SECONDS);
        assertThat(message).as("a message arrived").isNotNull();
        subscription.close();
        return message;
    }

    void send(OutboundMessage message) {
        producer.publish(destination, message).toCompletableFuture().join();
    }

    @Override
    public void close() {
        consumer.close();
        producer.close();
    }
}
