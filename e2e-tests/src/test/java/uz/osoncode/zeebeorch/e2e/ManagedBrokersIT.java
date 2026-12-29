package uz.osoncode.zeebeorch.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.TestSocketUtils;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.lifecycle.Startables;
import uz.osoncode.zeebeorch.e2e.conformance.Brokers;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.orchestrator.support.Scenario;

/** Workers written in the UI get their jobs through the broker that their version names. */
class ManagedBrokersIT {

    private static GenericContainer<?> builder;
    private static GenericContainer<?> runtime;

    @BeforeAll
    static void start() {
        Map<String, String> settings = new HashMap<>();
        Stream.of("kafka", "rabbitmq", "activemq").parallel().map(Brokers::get).toList().forEach(broker -> settings.putAll(broker.settings()));
        Orchestrator.startWith(settings);
        String token = Orchestrator.admin().createToken("RUNTIME");
        builder = Containers.jsBuilder(token);
        runtime = Containers.jsRuntime(token, TestSocketUtils.findAvailableTcpPort()).withEnv("KAFKA_URI", Brokers.get("kafka").uri()).withEnv("RABBITMQ_URI", Brokers.get("rabbitmq").uri()).withEnv("ACTIVEMQ_URI", Brokers.get("activemq").uri());
        Startables.deepStart(builder, runtime).join();
    }

    @AfterAll
    static void stop() {
        builder.stop();
        runtime.stop();
    }

    @ParameterizedTest
    @ValueSource(strings = {"kafka", "rabbitmq", "activemq"})
    void shouldFinishTheProcess_throughEachBroker(String transport) {
        Scenario scenario = new Scenario();
        new ManagedVersions(scenario, "JAVASCRIPT").deploy(Map.of("sourceCode", "export default (job) => ({ doubled: job.variables.amount * 2 })", "transport", transport));

        long instance = scenario.start(Map.of("amount", 21));

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("end"));
        assertThat(Orchestrator.admin().get("/v1/pools").body().valueStream().filter(pool -> pool.get("jobType").asString().equals(scenario.jobType())).map(pool -> pool.get("transport").asString())).containsExactly(transport);
        assertThat(scenario.runs()).hasSize(1);
    }
}
