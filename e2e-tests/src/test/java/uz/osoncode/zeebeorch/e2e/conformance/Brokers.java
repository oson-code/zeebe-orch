package uz.osoncode.zeebeorch.e2e.conformance;

import java.text.MessageFormat;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.testcontainers.activemq.ActiveMQContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;

/** The brokers, each started when it is first used. */
public final class Brokers {

    /**
     * One broker.
     *
     * @param uri     its address, as the orchestrator takes it.
     * @param options for the orchestrator.
     * @param more    environment variables for the worker program.
     */
    public record Broker(String transport, String uri, Map<String, String> options, Map<String, String> more) {

        /** @return the settings that make the orchestrator use it. */
        public Map<String, String> settings() {
            Map<String, String> settings = new HashMap<>(Map.of(MessageFormat.format("services.brokers.transports.{0}.uri", transport), uri));
            options.forEach((option, value) -> settings.put(MessageFormat.format("services.brokers.transports.{0}.options.{1}", transport, option), value));
            return settings;
        }
    }

    private static final int STOMP_PORT = 61613;
    private static final Map<String, Supplier<Broker>> STARTS = Map.of("redis", Brokers::redis, "kafka", Brokers::kafka, "rabbitmq", Brokers::rabbitMq, "activemq", Brokers::activeMq);
    private static final Map<String, Broker> RUNNING = new ConcurrentHashMap<>();

    private Brokers() {
    }

    public static Broker get(String transport) {
        return RUNNING.computeIfAbsent(transport, name -> STARTS.get(name).get());
    }

    private static Broker redis() {
        return new Broker("redis", Orchestrator.redisUri(), Map.of(), Map.of());
    }

    private static Broker kafka() {
        KafkaContainer container = new KafkaContainer("apache/kafka:4.4.0");
        container.start();
        return new Broker("kafka", container.getBootstrapServers(), Map.of("partitions", "4"), Map.of());
    }

    private static Broker rabbitMq() {
        RabbitMQContainer container = new RabbitMQContainer("rabbitmq:4.4-management-alpine");
        container.start();
        return new Broker("rabbitmq", container.getAmqpUrl(), Map.of(), Map.of());
    }

    private static Broker activeMq() {
        ActiveMQContainer container = new ActiveMQContainer("apache/activemq-classic:6.2.0");
        container.start();
        String stomp = MessageFormat.format("stomp://{0}:{1}", container.getHost(), String.valueOf(container.getMappedPort(STOMP_PORT)));
        return new Broker("activemq", container.getBrokerUrl(), Map.of(), Map.of("BROKER_STOMP_URI", stomp));
    }
}
