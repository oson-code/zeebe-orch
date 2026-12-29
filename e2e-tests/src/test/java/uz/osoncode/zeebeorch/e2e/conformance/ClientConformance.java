package uz.osoncode.zeebeorch.e2e.conformance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.camunda.client.api.search.response.Incident;
import io.camunda.client.api.search.response.Variable;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.orchestrator.support.Scenario;
import uz.osoncode.zeebeorch.transport.adapter.OutboundMessage;

/** What every client has to do, whatever its language. The orchestrator, Camunda and the broker are real. */
abstract class ClientConformance {

    private static final Duration SOON = Duration.ofSeconds(30);
    private static final Map<String, Object> SHORT_LIMITS = Map.of("zeebeTimeoutSeconds", 10, "leaseTtlSeconds", 5, "reconnectGraceSeconds", 2);

    @RegisterExtension
    final Report report;

    private final Brokers.Broker broker;
    private final WorkerProgram program;
    private final TestService service = new TestService();
    private Scenario scenario;
    private String name;

    ClientConformance(String transport, WorkerProgram program) {
        Orchestrator.start();
        this.broker = Brokers.get(transport);
        this.program = program;
        this.report = new Report(program::output);
    }

    @BeforeEach
    void prepare() {
        Map<String, String> settings = new HashMap<>(Map.of("services.brokers.default-transport", broker.transport()));
        settings.putAll(broker.settings());
        Orchestrator.startWith(settings);
        scenario = new Scenario();
        name = scenario.jobType();
    }

    @AfterEach
    void end() {
        program.kill();
        service.close();
    }

    @Test
    void shouldHandOverEverythingUnchanged() {
        startProgram();
        Map<String, Object> value = new HashMap<>(Map.of("large", 9007199254740993L, "text", "O‘zbekiston ✓", "list", List.of(1, "a", true)));
        value.put("nothing", null);

        long instance = start("echo", Map.of("value", value));

        await().atMost(SOON).untilAsserted(() -> assertThat(variables(instance)).containsKeys("echo", "key", "region"));
        assertThat(JsonMapper.shared().readTree(variables(instance).get("echo"))).isEqualTo(JsonMapper.shared().readTree("{\"large\":9007199254740993,\"text\":\"O‘zbekiston ✓\",\"list\":[1,\"a\",true],\"nothing\":null}"));
        assertThat(variables(instance)).containsEntry("region", "\"eu\"");
    }

    @Test
    void shouldPassOnEachKindOfAnswer() {
        startProgram();
        long nothing = start("nothing", Map.of());
        long failed = start("fail", Map.of());
        long error = start("error", Map.of());

        await().atMost(SOON).untilAsserted(() -> assertThat(scenario.completedElements(nothing)).contains("end"));
        await().atMost(SOON).untilAsserted(() -> assertThat(incident(failed)).contains("failed on purpose"));
        await().atMost(SOON).untilAsserted(() -> assertThat(incident(error)).contains("E1"));
    }

    @Test
    void shouldFailTheJob_whenTheCodeIsBroken() {
        startProgram();
        long instance = start("bug", Map.of());

        await().atMost(SOON).untilAsserted(() -> assertThat(incident(instance)).contains("broken on purpose"));
    }

    @Test
    void shouldRunOnce_whenTheMessageArrivesSeveralTimes() throws Exception {
        try (Interceptor messages = new Interceptor(broker, name)) {
            long instance = start("work", Map.of());
            OutboundMessage message = messages.take();
            messages.send(new OutboundMessage("garbage", "not a job".getBytes(StandardCharsets.UTF_8), Map.of(), 0));
            messages.send(message);
            messages.send(message);
            messages.send(message);
            startProgram();

            await().atMost(SOON).untilAsserted(() -> assertThat(service.started(name)).isEqualTo(1));
            service.release(name);
            await().atMost(SOON).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("end"));
        }
        assertThat(service.started(name)).isEqualTo(1);
        assertThat(scenario.runs()).hasSize(1);
    }

    @Test
    void shouldKeepTheJob_whenItTakesLongerThanItsLease() throws InterruptedException {
        startProgram();
        long instance = start("work", Map.of());

        await().atMost(SOON).untilAsserted(() -> assertThat(service.started(name)).isEqualTo(1));
        Thread.sleep(Duration.ofSeconds(12));
        assertThat(scenario.state()).isEqualTo("CLAIMED");
        service.release(name);

        await().atMost(SOON).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("end"));
        assertThat(service.started(name)).isEqualTo(1);
        assertThat(scenario.runs()).hasSize(1);
    }

    @Test
    void shouldTellTheCode_whenTheProcessIsCancelled() {
        startProgram();
        long instance = start("work", Map.of());
        await().atMost(SOON).untilAsserted(() -> assertThat(service.started(name)).isEqualTo(1));

        Orchestrator.CAMUNDA.newCancelInstanceCommand(instance).send().join();

        await().atMost(SOON).untilAsserted(() -> assertThat(service.cancelled(name)).isEqualTo(1));
    }

    @Test
    void shouldDoAStepOnce_whenTheJobRunsTwice() {
        startProgram();

        long instance = start("once", Map.of());

        await().atMost(SOON).untilAsserted(() -> assertThat(variables(instance)).containsEntry("receipt", "1"));
        assertThat(service.charges(name)).isEqualTo(1);
        assertThat(scenario.runs()).hasSize(2);
    }

    @Test
    void shouldLetAPersonDecide_whenTheOutcomeIsUnknown() {
        startProgram();

        start("unknown", Map.of());

        await().atMost(SOON).untilAsserted(() -> assertThat(scenario.state()).isEqualTo("HELD"));
        assertThat(scenario.runs().toString()).contains("no answer from the bank");
        assertThat(service.charges(name)).isEqualTo(1);
    }

    @Test
    void shouldFinishTheJob_whenTheProgramIsAskedToStop() throws Exception {
        startProgram();
        long instance = start("work", Map.of());
        await().atMost(SOON).untilAsserted(() -> assertThat(service.started(name)).isEqualTo(1));

        Thread stopping = Thread.ofVirtual().start(program::stop);
        await().atMost(SOON).untilAsserted(() -> assertThat(workerStates()).doesNotContain("ACTIVE"));
        service.release(name);

        await().atMost(SOON).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("end"));
        assertThat(stopping.join(Duration.ofSeconds(15))).as("the program ended").isTrue();
        assertThat(scenario.runs()).hasSize(1);
    }

    @Test
    void shouldHoldTheJob_whenTheProgramDies() {
        startProgram();
        start("work", Map.of());
        await().atMost(SOON).untilAsserted(() -> assertThat(service.started(name)).isEqualTo(1));

        program.kill();

        await().atMost(SOON).untilAsserted(() -> assertThat(scenario.state()).isEqualTo("HELD"));
        assertThat(service.started(name)).isEqualTo(1);
    }

    @Test
    void shouldDeliverTheAnswer_whenTheOrchestratorWasAway() throws InterruptedException {
        startProgram();
        long instance = start("work", Map.of());
        await().atMost(SOON).untilAsserted(() -> assertThat(service.started(name)).isEqualTo(1));

        Orchestrator.stop();
        service.release(name);
        Thread.sleep(Duration.ofSeconds(3));
        Orchestrator.start();

        await().atMost(SOON).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("end"));
        assertThat(service.started(name)).isEqualTo(1);
        assertThat(scenario.runs()).hasSize(1);
    }

    /** Starts the program and waits until it is registered. */
    private void startProgram() {
        Map<String, String> environment = new HashMap<>(broker.more());
        environment.putAll(Map.of("ORCHESTRATOR_URL", Orchestrator.url(), "ORCHESTRATOR_TOKEN", Orchestrator.admin().createToken("WORKER"), "BROKER", broker.transport(), "BROKER_URI", broker.uri(),
                "JOB_TYPE", name, "SERVICE_URL", service.url()));
        program.start(environment);
        await().atMost(SOON).untilAsserted(() -> assertThat(workerStates()).contains("ACTIVE"));
        scenario.configure(SHORT_LIMITS);
    }

    private long start(String kind, Map<String, Object> more) {
        Map<String, Object> variables = new HashMap<>(more);
        variables.putAll(Map.of("case", kind, "name", name));
        return scenario.start(variables);
    }

    private List<String> workerStates() {
        return Orchestrator.admin().get(MessageFormat.format("/v1/workers?jobType={0}", name)).body().valueStream().filter(worker -> worker.toString().contains(name)).map(worker -> worker.get("state").asString()).toList();
    }

    private static Map<String, String> variables(long instance) {
        return Orchestrator.CAMUNDA.newVariableSearchRequest().filter(filter -> filter.processInstanceKey(instance)).send().join().items().stream().collect(Collectors.toMap(Variable::getName, Variable::getValue));
    }

    private static String incident(long instance) {
        return Orchestrator.CAMUNDA.newIncidentSearchRequest().filter(filter -> filter.processInstanceKey(instance)).send().join().items().stream().map(Incident::getErrorMessage).collect(Collectors.joining("; "));
    }
}
