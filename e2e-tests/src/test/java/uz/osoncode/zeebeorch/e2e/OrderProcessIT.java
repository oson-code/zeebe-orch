package uz.osoncode.zeebeorch.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.camunda.client.api.search.enums.ElementInstanceState;
import io.camunda.client.api.search.response.ElementInstance;
import io.camunda.client.api.search.response.UserTask;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.TestSocketUtils;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.lifecycle.Startables;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.e2e.conformance.Brokers;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;

/**
 * The process of {@code examples/order} with its own files: a user task, parallel branches, a list of items, a called process, error events and a message.
 * Its workers are written in three languages, and each language gets its jobs through another broker. Nothing here uses Redis.
 */
class OrderProcessIT {

    private static final Duration SOON = Duration.ofSeconds(60);
    private static final String VOLUME = MessageFormat.format("zeebe-orch-e2e-{0}", UUID.randomUUID());
    private static final int SHOP_PORT = TestSocketUtils.findAvailableTcpPort();
    private static final List<Map<String, Object>> SMALL = List.of(item("pen", 20, 2), item("paper", 15, 3));

    private static List<GenericContainer<?>> programs;

    @BeforeAll
    static void start() {
        Brokers.Broker kafka = Brokers.get("kafka");
        Brokers.Broker rabbitMq = Brokers.get("rabbitmq");
        Brokers.Broker activeMq = Brokers.get("activemq");
        Map<String, String> settings = new HashMap<>(Map.of("services.brokers.default-transport", "activemq", "services.brokers.transports.redis.uri", ""));
        Stream.of(kafka, rabbitMq, activeMq).forEach(broker -> settings.putAll(broker.settings()));
        Orchestrator.startWith(settings);
        deployProcesses();
        String token = Orchestrator.admin().createToken("RUNTIME");
        GenericContainer<?> sandbox = Containers.scalaSandbox(VOLUME);
        programs = List.of(Containers.jsBuilder(token), Containers.jsRuntime(token, TestSocketUtils.findAvailableTcpPort()).withEnv(Map.of("REDIS_URI", "", "KAFKA_URI", kafka.uri())),
                Containers.scalaRuntime(token, VOLUME, TestSocketUtils.findAvailableTcpPort()).withEnv(Map.of("REDIS_URI", "", "RABBITMQ_URI", rabbitMq.uri())).dependsOn(sandbox), sandbox, Containers.orderShop(SHOP_PORT),
                Containers.orderWorkers().withEnv(Map.of("SHOP_URL", MessageFormat.format("http://127.0.0.1:{0}", String.valueOf(SHOP_PORT)), "ZEEBE_ORCH_URL", Orchestrator.url(), "ZEEBE_ORCH_TOKEN", Orchestrator.admin().createToken("WORKER"),
                        "BROKER", "activemq", "BROKER_URI", activeMq.more().get("BROKER_STOMP_URI"))));
        Startables.deepStart(programs).join();
        new ManagedVersions("item-reserve", "JAVASCRIPT").deploy(Map.of("sourceCode", source("item-reserve.js"), "libraries", Map.of("date-fns", "4.1.0"), "transport", "kafka"));
        new ManagedVersions("order-confirm", "SCALA").deploy(Map.of("sourceCode", source("order-confirm.scala"), "transport", "rabbitmq"));
        await().atMost(SOON).untilAsserted(() -> assertThat(pools()).containsEntry("order-check", "activemq").containsEntry("payment-charge", "activemq").containsEntry("payment-receipt", "activemq").containsEntry("order-undo", "activemq")
                .containsEntry("item-reserve", "kafka").containsEntry("order-confirm", "rabbitmq"));
    }

    @AfterAll
    static void stop() {
        programs.forEach(GenericContainer::stop);
        DockerClientFactory.instance().client().removeVolumeCmd(VOLUME).exec();
    }

    @Test
    void shouldDeliverTheOrder_whenEverythingGoesWell() {
        Order order = new Order(SMALL, "visa");
        order.deliver();

        JsonNode response = order.end("End_Order_Delivered");

        assertThat(response.get("code").asString()).isEqualTo("OK");
        assertThat(response.at("/data/reservations").valueStream().map(reservation -> reservation.get("place").asString())).containsExactly("shelf PEN", "shelf PAPER");
        assertThat(response.at("/data/letter").asString()).contains(order.id, "2 items");
        assertThat(order.calls("charge")).isEqualTo(1);
        assertThat(order.calls("archive")).as("the archive is busy at the first try").isEqualTo(2);
    }

    @Test
    void shouldWaitForAPerson_whenTheOrderIsLarge() {
        Order approved = new Order(List.of(item("car", 2, 900)), "visa");
        Order rejected = new Order(List.of(item("car", 2, 900)), "visa");

        approved.decide(true);
        approved.deliver();
        rejected.decide(false);

        approved.end("End_Order_Delivered");
        assertThat(rejected.end("End_Order_Rejected").get("code").asString()).isEqualTo("REJECTED");
        assertThat(approved.calls("charge")).isEqualTo(1);
        assertThat(rejected.calls("charge")).isZero();
    }

    @Test
    void shouldTakeTheErrorEvent_whenAWorkerRefuses() {
        Order empty = new Order(List.of(), "visa");
        Order declined = new Order(SMALL, "declined");
        Order missing = new Order(List.of(item("pen", 1, 10), item("ink", 500, 1), item("paper", 2, 5)), "visa");

        assertThat(empty.end("End_Order_Invalid").get("code").asString()).as("Python").isEqualTo("ORDER_INVALID");
        assertThat(declined.end("End_Order_Undone").get("code").asString()).as("Python, in the called process").isEqualTo("CARD_DECLINED");
        assertThat(missing.end("End_Order_Undone").get("code").asString()).as("JavaScript, for one of the items").isEqualTo("OUT_OF_STOCK");
        assertThat(declined.calls("undo")).isEqualTo(1);
        assertThat(missing.calls("undo")).isEqualTo(1);
    }

    @Test
    void shouldChargeEachCardOnce_whenManyOrdersComeAtOnce() {
        List<Order> orders = IntStream.range(0, 20).parallel().mapToObj(i -> new Order(SMALL, "visa")).toList();
        orders.forEach(Order::deliver);

        assertThat(orders).allSatisfy(order -> {
            order.end("End_Order_Delivered");
            assertThat(order.calls("charge")).isEqualTo(1);
        });
    }

    /** One instance of the process. */
    private static final class Order {

        private final String id = MessageFormat.format("o-{0}", UUID.randomUUID());
        private final long instance;

        Order(List<Map<String, Object>> items, String card) {
            Map<String, Object> request = Map.of("orderId", id, "customer", "Anna", "cardToken", card, "items", items);
            instance = Orchestrator.CAMUNDA.newCreateInstanceCommand().bpmnProcessId("order-fulfilment").latestVersion().variables(Map.of("orderRequest", request)).send().join().getProcessInstanceKey();
        }

        void deliver() {
            Orchestrator.CAMUNDA.newPublishMessageCommand().messageName("order-delivered").correlationKey(id).timeToLive(Duration.ofMinutes(10)).send().join();
        }

        void decide(boolean approved) {
            List<UserTask> tasks = await().atMost(SOON).until(() -> Orchestrator.CAMUNDA.newUserTaskSearchRequest().filter(filter -> filter.processInstanceKey(instance)).send().join().items(), found -> !found.isEmpty());
            Orchestrator.CAMUNDA.newCompleteUserTaskCommand(tasks.getFirst().getUserTaskKey()).variables(Map.of("approved", approved)).send().join();
        }

        /** Waits for the end and returns the response. */
        JsonNode end(String element) {
            await().atMost(SOON).untilAsserted(() -> assertThat(ends()).containsExactly(element));
            String response = await().atMost(SOON).until(() -> Orchestrator.CAMUNDA.newVariableSearchRequest().filter(filter -> filter.processInstanceKey(instance).name("orderResponse")).withFullValues().send().join().items(),
                    found -> !found.isEmpty()).getFirst().getValue();
            return JsonMapper.shared().readTree(response);
        }

        int calls(String what) {
            return shopCalls().at(MessageFormat.format("/{0}/{1}", what, id)).asInt(0);
        }

        private List<String> ends() {
            return Orchestrator.CAMUNDA.newElementInstanceSearchRequest().filter(filter -> filter.processInstanceKey(instance).state(ElementInstanceState.COMPLETED)).send().join().items().stream().map(ElementInstance::getElementId)
                    .filter(name -> name.startsWith("End_Order")).toList();
        }
    }

    private static JsonNode shopCalls() {
        try (HttpClient client = HttpClient.newHttpClient()) {
            URI address = URI.create(MessageFormat.format("http://127.0.0.1:{0}/", String.valueOf(SHOP_PORT)));
            return JsonMapper.shared().readTree(client.send(HttpRequest.newBuilder(address).build(), HttpResponse.BodyHandlers.ofString()).body());
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException("the shop does not answer", e);
        }
    }

    private static void deployProcesses() {
        Orchestrator.CAMUNDA.newDeployResourceCommand().addResourceStringUtf8(source("payment.bpmn"), "payment.bpmn").addResourceStringUtf8(source("order.bpmn"), "order.bpmn").send().join();
    }

    private static Map<String, String> pools() {
        Map<String, String> transports = new HashMap<>();
        Orchestrator.admin().get("/v1/pools").body().valueStream().filter(pool -> pool.get("available").asBoolean()).forEach(pool -> transports.put(pool.get("jobType").asString(), pool.get("transport").asString()));
        return transports;
    }

    private static Map<String, Object> item(String sku, int quantity, int price) {
        return Map.of("sku", sku, "quantity", quantity, "price", price);
    }

    private static String source(String file) {
        return Containers.read(Containers.ORDER_EXAMPLE.resolve(file));
    }
}
