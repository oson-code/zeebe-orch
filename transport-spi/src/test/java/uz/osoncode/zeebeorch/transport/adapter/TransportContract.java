package uz.osoncode.zeebeorch.transport.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.transport.exception.TransportException;

/** What every broker adapter must do. Each broker module extends this and runs it against the real broker. */
public abstract class TransportContract {

    private static final Duration PATIENCE = Duration.ofSeconds(30);

    protected abstract TransportFactory factory();

    /** @return settings of a running broker, tuned to deliver failed messages again within a few seconds. */
    protected abstract TransportSettings running();

    /** @return settings that point to nothing. */
    protected abstract TransportSettings unreachable();

    /** @return whether the broker reports its backlog. */
    protected boolean reportsLag() {
        return true;
    }

    /** @return whether any worker can get any message. */
    protected boolean sharesWhileBusy() {
        return true;
    }

    protected final Destination destination = new Destination("contract-" + UUID.randomUUID(), "workers");
    protected final Queue<String> seen = new ConcurrentLinkedQueue<>();
    protected ProducerAdapter producer;
    protected ConsumerAdapter consumer;

    @BeforeEach
    void connect() {
        producer = factory().createProducer(running());
        consumer = factory().createConsumer(running());
        producer.ensureDestination(destination);
    }

    @AfterEach
    void disconnect() {
        consumer.close();
        producer.close();
    }

    @Test
    void shouldBeFoundOnTheClassPath() {
        assertThat(TransportRegistry.discover().get(factory().transport())).hasSameClassAs(factory());
        assertThat(producer.transport()).isEqualTo(factory().transport());
    }

    @Test
    void shouldDeliverBodyAndHeadersUnchanged() throws Exception {
        CompletableFuture<InboundMessage> received = new CompletableFuture<>();
        byte[] body = "{\"name\":\"Олим ʻ\"}".getBytes(StandardCharsets.UTF_8);
        String trace = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";
        producer.publish(destination, new OutboundMessage("id-1", body, Map.of("traceparent", trace, "zo-mode", "ACTIVE"), 3)).toCompletableFuture().get();

        try (Subscription ignored = consumer.subscribe(destination, "c1", 1, (message, confirm) -> {
            confirm.run();
            received.complete(message);
        })) {
            InboundMessage message = received.get(PATIENCE.toSeconds(), TimeUnit.SECONDS);
            assertThat(message.body()).isEqualTo(body);
            assertThat(message.headers()).containsEntry("traceparent", trace).containsEntry("zo-mode", "ACTIVE");
        }
    }

    @Test
    void shouldKeepMessages_publishedBeforeAnyWorkerExists() {
        publish(5);

        try (Subscription ignored = consumer.subscribe(destination, "c1", 2, this::record)) {
            await(() -> seen.size() == 5);
        }
    }

    @Test
    void shouldAcceptEnsureDestination_whenItAlreadyExists() {
        publish(1);
        producer.ensureDestination(destination);

        try (Subscription ignored = consumer.subscribe(destination, "c1", 1, this::record)) {
            await(() -> seen.size() == 1);
        }
    }

    @Test
    void shouldShareMessages_betweenWorkersOfOneGroup() {
        try (ConsumerAdapter other = factory().createConsumer(running());
             Subscription first = consumer.subscribe(destination, "c1", 2, this::record);
             Subscription second = other.subscribe(destination, "c2", 2, this::record)) {
            List<String> ids = publish(60);
            await(() -> seen.size() >= 60);
            assertThat(seen).containsExactlyInAnyOrderElementsOf(ids);
        }
    }

    @Test
    void shouldDeliverAgain_whenTheHandlerFails() {
        AtomicInteger attempts = new AtomicInteger();
        publish(1);

        try (Subscription ignored = consumer.subscribe(destination, "c1", 1, (message, confirm) -> {
            if (attempts.incrementAndGet() < 3) {
                throw new IllegalStateException("cannot reach the orchestrator");
            }
            record(message, confirm);
        })) {
            await(() -> seen.size() == 1);
        }
        assertThat(attempts).hasValue(3);
    }

    @Test
    void shouldNotDeliverAgain_whenTheHandlerFailsAfterConfirming() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        publish(1);

        try (Subscription ignored = consumer.subscribe(destination, "c1", 1, (message, confirm) -> {
            attempts.incrementAndGet();
            confirm.run();
            throw new IllegalStateException("the job itself failed");
        })) {
            await(() -> attempts.get() == 1);
            Thread.sleep(3000);
        }
        assertThat(attempts).hasValue(1);
    }

    @Test
    void shouldNeverRunMoreHandlers_thanTheConcurrency() {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        publish(12);

        try (Subscription ignored = consumer.subscribe(destination, "c1", 3, (message, confirm) -> {
            confirm.run();
            most.accumulateAndGet(running.incrementAndGet(), Math::max);
            Thread.sleep(150);
            running.decrementAndGet();
            seen.add("x");
        })) {
            await(() -> seen.size() == 12);
        }
        assertThat(most).hasValue(3);
    }

    @Test
    void shouldPassOnUnfinishedMessages_whenAWorkerLeaves() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        publish(3);
        Subscription leaving = consumer.subscribe(destination, "c1", 1, (message, confirm) -> {
            entered.countDown();
            throw new IllegalStateException("never confirms");
        });
        assertThat(entered.await(PATIENCE.toSeconds(), TimeUnit.SECONDS)).isTrue();
        leaving.close();

        try (ConsumerAdapter other = factory().createConsumer(running()); Subscription ignored = other.subscribe(destination, "c2", 1, this::record)) {
            await(() -> seen.size() == 3);
        }
    }

    @Test
    void shouldLeaveMessagesToOthers_whenAllHandlersAreBusy() throws Exception {
        assumeTrue(sharesWhileBusy());
        CountDownLatch busy = new CountDownLatch(1);
        CountDownLatch end = new CountDownLatch(1);
        try (Subscription first = consumer.subscribe(destination, "c1", 1, (message, confirm) -> {
            confirm.run();
            busy.countDown();
            end.await();
        })) {
            publish(1);
            assertThat(busy.await(20, TimeUnit.SECONDS)).isTrue();
            publish(4);
            // long enough for the first worker to take messages that it has no time for
            Thread.sleep(300);
            try (Subscription second = consumer.subscribe(destination, "c2", 1, this::record)) {
                await(() -> seen.size() == 4);
            } finally {
                end.countDown();
            }
        }
    }

    @Test
    void shouldWaitForRunningHandlers_whenClosing() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        publish(1);
        Subscription subscription = consumer.subscribe(destination, "c1", 1, (message, confirm) -> {
            entered.countDown();
            Thread.sleep(500);
            record(message, confirm);
        });
        assertThat(entered.await(PATIENCE.toSeconds(), TimeUnit.SECONDS)).isTrue();

        subscription.close();

        assertThat(seen).hasSize(1);
    }

    @Test
    void shouldEndItsSubscriptions_whenTheConsumerIsClosed() {
        ConsumerAdapter leaving = factory().createConsumer(running());
        Queue<String> takenByTheLeaving = new ConcurrentLinkedQueue<>();
        leaving.subscribe(destination, "c1", 1, (message, confirm) -> {
            confirm.run();
            takenByTheLeaving.add("message");
        });
        publish(1);
        await(() -> takenByTheLeaving.size() == 1);

        leaving.close();
        publish(5);

        try (Subscription ignored = consumer.subscribe(destination, "c2", 1, this::record)) {
            await(() -> seen.size() == 5);
        }
        assertThat(takenByTheLeaving).hasSize(1);
        assertThatThrownBy(() -> leaving.subscribe(destination, "c1", 1, this::record)).isInstanceOf(TransportException.class);
    }

    @Test
    void shouldReportTheBacklog_orSayItCannot() {
        publish(7);
        if (!reportsLag()) {
            assertThat(producer.lag(destination)).isEqualTo(BrokerLag.UNKNOWN);
            return;
        }
        await(() -> producer.lag(destination).waiting().orElse(-1) == 7);
        try (Subscription ignored = consumer.subscribe(destination, "c1", 4, this::record)) {
            await(() -> producer.lag(destination).waiting().orElse(-1) == 0);
        }
        assertThat(producer.lag(new Destination("missing-" + UUID.randomUUID(), "workers"))).isEqualTo(BrokerLag.UNKNOWN);
    }

    @Test
    void shouldReportFailure_whenTheBrokerIsUnreachable() {
        assertThat(producer.healthy()).isTrue();
        try (ProducerAdapter broken = factory().createProducer(unreachable())) {
            assertThat(broken.healthy()).isFalse();
            assertThat(broken.lag(destination)).isEqualTo(BrokerLag.UNKNOWN);
            assertThatThrownBy(() -> broken.ensureDestination(destination)).isInstanceOf(TransportException.class);
            assertThatThrownBy(() -> broken.publish(destination, message("id")).toCompletableFuture().get(40, TimeUnit.SECONDS)).hasCauseInstanceOf(TransportException.class);
        }
    }

    protected void record(InboundMessage message, Runnable confirm) {
        confirm.run();
        seen.add(new String(message.body(), StandardCharsets.UTF_8));
    }

    protected List<String> publish(int count) {
        List<String> ids = IntStream.range(0, count).mapToObj(n -> UUID.randomUUID().toString()).toList();
        List<CompletableFuture<PublishReceipt>> receipts = new ArrayList<>();
        ids.forEach(id -> receipts.add(producer.publish(destination, message(id)).toCompletableFuture()));
        receipts.forEach(receipt -> assertThat(receipt.join().brokerMessageId()).isNotBlank());
        return ids;
    }

    protected static OutboundMessage message(String id) {
        return new OutboundMessage(id, id.getBytes(StandardCharsets.UTF_8), Map.of("zo-dispatch-id", id), 0);
    }

    protected static void await(BooleanSupplier condition) {
        long end = System.nanoTime() + PATIENCE.toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("gave up waiting").isLessThan(end);
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
