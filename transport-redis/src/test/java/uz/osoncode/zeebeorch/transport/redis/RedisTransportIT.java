package uz.osoncode.zeebeorch.transport.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.text.MessageFormat;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import uz.osoncode.zeebeorch.transport.adapter.Subscription;
import uz.osoncode.zeebeorch.transport.adapter.TransportContract;
import uz.osoncode.zeebeorch.transport.adapter.TransportFactory;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;
import uz.osoncode.zeebeorch.transport.exception.TransportException;

class RedisTransportIT extends TransportContract {

    private static final GenericContainer<?> BROKER = new GenericContainer<>("redis:8.8.4-alpine").withExposedPorts(6379);

    static {
        BROKER.start();
    }

    @Override
    protected TransportFactory factory() {
        return new RedisTransportFactory();
    }

    @Override
    protected TransportSettings running() {
        return new TransportSettings(MessageFormat.format("redis://{0}:{1}", BROKER.getHost(), String.valueOf(BROKER.getMappedPort(6379))), Map.of("redelivery-ms", "500"));
    }

    @Override
    protected TransportSettings unreachable() {
        return new TransportSettings("redis://localhost:1", Map.of());
    }

    @Test
    void shouldWorkAgain_whenRedisLostItsData() throws Exception {
        try (Subscription ignored = consumer.subscribe(destination, "c1", 1, this::record)) {
            publish(1);
            await(() -> seen.size() == 1);

            BROKER.execInContainer("redis-cli", "del", destination.name());
            assertThatThrownBy(() -> producer.publish(destination, message("lost")).toCompletableFuture().get()).hasCauseInstanceOf(TransportException.class);
            producer.ensureDestination(destination);
            publish(1);

            await(() -> seen.size() == 2);
        }
    }

    @Test
    void shouldLeaveNoConnections_whenSubscriptionsEnd() {
        long before = connections();
        for (int i = 1; i <= 3; i++) {
            int expected = i;
            try (Subscription ignored = consumer.subscribe(destination, "c1", 1, this::record)) {
                publish(1);
                await(() -> seen.size() == expected);
                assertThat(connections()).isGreaterThan(before);
            }
        }

        await(() -> connections() == before);
    }

    private static long connections() {
        try {
            return BROKER.execInContainer("redis-cli", "client", "list").getStdout().lines().filter(line -> line.contains("id=")).count();
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
