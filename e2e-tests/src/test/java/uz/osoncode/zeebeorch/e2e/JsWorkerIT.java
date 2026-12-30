package uz.osoncode.zeebeorch.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.camunda.client.api.search.response.Variable;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.lifecycle.Startables;
import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.orchestrator.support.Ports;
import uz.osoncode.zeebeorch.orchestrator.support.Scenario;

/** Workers written in JavaScript, from the source code to the finished process. */
class JsWorkerIT {

    private static final Duration SOON = Duration.ofSeconds(30);

    private static final int MANAGEMENT_PORT = Ports.free();

    private static GenericContainer<?> builder;
    private static GenericContainer<?> runtime;

    private final Scenario scenario = new Scenario();
    private final ManagedVersions versions = new ManagedVersions(scenario, "JAVASCRIPT");
    private final PaymentService payments = new PaymentService();

    @BeforeAll
    static void start() {
        // not the brokers of the test class before
        Orchestrator.startWith(Map.of());
        String token = Orchestrator.admin().createToken("RUNTIME");
        builder = Containers.jsBuilder(token);
        runtime = Containers.jsRuntime(token, MANAGEMENT_PORT).withEnv("EGRESS_OPENED_HOSTS", "localhost");
        Startables.deepStart(builder, runtime).join();
    }

    @AfterAll
    static void stop() {
        builder.stop();
        runtime.stop();
    }

    @AfterEach
    void close() {
        payments.close();
    }

    @Test
    void shouldFinishTheProcess_withALibraryASecretAndACallOutside() {
        versions.deploy(Map.of("sourceCode", """
                import { addDays, formatISO } from 'date-fns';

                export default async function (job, ctx) {
                  console.log('the key is', ctx.secrets.API_KEY);
                  const receipt = await ctx.once('charge', async () => {
                    const answer = await ctx.http.post(job.variables.url, { json: { sum: job.variables.sum }, headers: { Authorization: ctx.secrets.API_KEY } });
                    return answer.json().receipt;
                  });
                  const topology = await ctx.camunda.get('/topology');
                  return { receipt, brokers: topology.brokers.length, due: formatISO(addDays(new Date(2026, 0, 30), 3), { representation: 'date' }) };
                }""", "libraries", Map.of("date-fns", "4.1.0"), "secrets", Map.of("API_KEY", ManagedVersions.secret(scenario, "s3cr3t-value")),
                "egressAllowlist", List.of(payments.host()), "camundaPermissions", List.of("GET /topology")));

        long instance = scenario.start(Map.of("sum", 5, "url", payments.url("/charge")));

        await().atMost(SOON).untilAsserted(() -> assertThat(variables(instance)).containsEntry("receipt", "\"r1\"").containsEntry("brokers", "1").containsEntry("due", "\"2026-02-02\""));
        assertThat(payments.keys).containsExactly("s3cr3t-value");
        assertThat(runtime.getLogs()).contains("the key is ***API_KEY***").doesNotContain("s3cr3t-value");
    }

    @Test
    void shouldHoldTheJob_whenTheCodeHasToBeStopped() {
        versions.deploy(Map.of("sourceCode", """
                export default async function (job, ctx) {
                  await ctx.http.post(job.variables.url);
                  while (true) {}
                }""", "limits", Map.of("timeoutSeconds", 10, "cpuSeconds", 1, "heapMb", 64, "outputKb", 64, "concurrency", 1), "egressAllowlist", List.of(payments.host())));

        scenario.start(Map.of("url", payments.url("/charge")));

        await().atMost(SOON).untilAsserted(() -> assertThat(scenario.state()).isEqualTo("HELD"));
        assertThat(scenario.runs().get(0).toString()).contains("CPU");
        assertThat(payments.charges).as("nobody pays twice").hasValue(1);
    }

    @Test
    void shouldHoldTheJob_whenAPaymentGetsNoAnswer() {
        versions.deploy(Map.of("sourceCode", "export default async (job, ctx) => { await ctx.http.post(job.variables.url, { timeoutMs: 500 }) }", "egressAllowlist", List.of(payments.host())));

        scenario.start(Map.of("url", payments.url("/charge-and-hang")));

        await().atMost(SOON).untilAsserted(() -> assertThat(scenario.state()).isEqualTo("HELD"));
        assertThat(payments.charges).hasValue(1);
    }

    @Test
    void shouldRunTheNewVersion_whenOneReplacesAnother() {
        versions.deploy(Map.of("sourceCode", "export default () => ({ by: 1 })"));
        long first = scenario.start(Map.of());
        await().atMost(SOON).untilAsserted(() -> assertThat(variables(first)).containsEntry("by", "1"));

        versions.deploy(Map.of("sourceCode", "export default () => ({ by: 2 })"));
        long second = scenario.start(Map.of());

        await().atMost(SOON).untilAsserted(() -> assertThat(variables(second)).containsEntry("by", "2"));
    }

    @Test
    void shouldTellTheAuthor_whenTheCodeCannotBeBuilt() {
        JsonNode built = versions.publish(Map.of("sourceCode", "import x from 'left-pad'; export default () => x"));

        assertThat(built.get("buildStatus").asString()).isEqualTo("FAILED");
        assertThat(built.get("buildLog").asString()).contains("Add left-pad to the libraries");
    }

    @Test
    void shouldBeReadyAndReportNumbers() {
        assertThat(get("/actuator/health/readiness")).contains("UP");
        assertThat(get("/actuator/prometheus")).contains("zeebe_orch_runtime_versions");
    }

    private static Map<String, String> variables(long instance) {
        return Orchestrator.CAMUNDA.newVariableSearchRequest().filter(filter -> filter.processInstanceKey(instance)).send().join().items().stream().collect(Collectors.toMap(Variable::getName, Variable::getValue));
    }

    private static String get(String path) {
        return RestClient.create(MessageFormat.format("http://localhost:{0}", String.valueOf(MANAGEMENT_PORT))).get().uri(path).retrieve().body(String.class);
    }
}
