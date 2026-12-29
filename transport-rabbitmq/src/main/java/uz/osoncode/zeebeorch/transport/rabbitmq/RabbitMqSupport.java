package uz.osoncode.zeebeorch.transport.rabbitmq;

import com.rabbitmq.client.ConnectionFactory;
import java.util.Map;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;
import uz.osoncode.zeebeorch.transport.exception.TransportException;

/** Connection setup and queue arguments. */
final class RabbitMqSupport {

    /** Zeebe priorities above this count as this. */
    static final int MAX_PRIORITY = 10;

    private RabbitMqSupport() {
    }

    static ConnectionFactory connectionFactory(TransportSettings settings) {
        ConnectionFactory factory = new ConnectionFactory();
        try {
            factory.setUri(settings.uri());
        } catch (Exception e) {
            // the cause may repeat the address with its password
            throw new TransportException("the RabbitMQ address is invalid");
        }
        factory.setConnectionTimeout(5000);
        factory.setAutomaticRecoveryEnabled(true);
        factory.setNetworkRecoveryInterval(2000);
        return factory;
    }

    /** Classic queues by default, because they order by priority. Option {@code queue-type} selects {@code quorum}. */
    static Map<String, Object> queueArguments(TransportSettings settings) {
        String type = settings.option("queue-type", "classic");
        return type.equals("classic") ? Map.of("x-queue-type", type, "x-max-priority", MAX_PRIORITY) : Map.of("x-queue-type", type);
    }
}
