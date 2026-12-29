package uz.osoncode.zeebeorch.transport.rabbitmq;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import uz.osoncode.zeebeorch.transport.adapter.Subscription;
import uz.osoncode.zeebeorch.transport.adapter.TransportContract;
import uz.osoncode.zeebeorch.transport.adapter.TransportFactory;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;

class RabbitMqTransportIT extends TransportContract {

    private static final RabbitMQContainer BROKER = new RabbitMQContainer("rabbitmq:4.4-management-alpine");

    static {
        BROKER.start();
    }

    @Override
    protected TransportFactory factory() {
        return new RabbitMqTransportFactory();
    }

    @Override
    protected TransportSettings running() {
        return new TransportSettings(BROKER.getAmqpUrl(), Map.of());
    }

    @Override
    protected TransportSettings unreachable() {
        return new TransportSettings("amqp://localhost:1", Map.of());
    }

    @Test
    void shouldReadOn_whenTheConnectionWasLostWhileTheWorkerWasBusy() throws Exception {
        CountDownLatch busy = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        try (Subscription ignored = consumer.subscribe(destination, "c1", 1, (message, confirm) -> {
            record(message, confirm);
            busy.countDown();
            finish.await();
        })) {
            publish(2);
            assertThat(busy.await(10, TimeUnit.SECONDS)).isTrue();
            // the worker has no time for the second message and stops reading
            Thread.sleep(2000);

            BROKER.execInContainer("rabbitmqctl", "close_all_connections", "test");
            finish.countDown();

            await(() -> seen.size() == 2);
        }
    }
}
