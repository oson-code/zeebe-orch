package uz.osoncode.zeebeorch.transport.activemq;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.MessageFormat;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.testcontainers.activemq.ActiveMQContainer;
import uz.osoncode.zeebeorch.transport.adapter.ProducerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.TransportContract;
import uz.osoncode.zeebeorch.transport.adapter.TransportFactory;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;

class ActiveMqTransportIT extends TransportContract {

    private static final ActiveMQContainer BROKER = new ActiveMQContainer("apache/activemq-classic:6.2.0").withUser("it-user").withPassword("it-p@ss");

    static {
        BROKER.start();
    }

    @Override
    protected TransportFactory factory() {
        return new ActiveMqTransportFactory();
    }

    @Override
    protected TransportSettings running() {
        return new TransportSettings(BROKER.getBrokerUrl().replace("tcp://", "tcp://it-user:it-p%40ss@"), Map.of());
    }

    @Override
    protected TransportSettings unreachable() {
        return new TransportSettings("tcp://localhost:1", Map.of());
    }

    @Override
    protected boolean reportsLag() {
        return false;
    }

    /** A list of brokers has no place for a user and a password. */
    @Test
    void shouldSignIn_whenTheCredentialsAreOptions() {
        TransportSettings settings = new TransportSettings(MessageFormat.format("failover:({0})", BROKER.getBrokerUrl()), Map.of("username", "it-user", "password", "it-p@ss"));

        try (ProducerAdapter producer = factory().createProducer(settings)) {
            assertThat(producer.healthy()).isTrue();
        }
    }
}
