package uz.osoncode.zeebeorch.transport.kafka;

import java.util.Map;
import org.testcontainers.kafka.KafkaContainer;
import uz.osoncode.zeebeorch.transport.adapter.TransportContract;
import uz.osoncode.zeebeorch.transport.adapter.TransportFactory;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;

class KafkaTransportIT extends TransportContract {

    private static final KafkaContainer BROKER = new KafkaContainer("apache/kafka:4.4.0");

    static {
        BROKER.start();
    }

    @Override
    protected TransportFactory factory() {
        return new KafkaTransportFactory();
    }

    @Override
    protected TransportSettings running() {
        return new TransportSettings(BROKER.getBootstrapServers(), Map.of("partitions", "4", "session.timeout.ms", "6000", "heartbeat.interval.ms", "1000"));
    }

    @Override
    protected TransportSettings unreachable() {
        return new TransportSettings("localhost:1", Map.of("max.block.ms", "2000"));
    }

    /** Kafka gives each partition to one worker, which has to work through it. */
    @Override
    protected boolean sharesWhileBusy() {
        return false;
    }
}
