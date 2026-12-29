package uz.osoncode.zeebeorch.orchestrator;

import java.util.Objects;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.text.MessageFormat;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.orchestrator.support.Api;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.orchestrator.support.Scenario;

/** Workers written in the UI, from their first version to a rollout. The runtime itself is played by the test. */
class ManagedWorkerIT {

    private static Api runtime;

    private final Api admin = Orchestrator.admin();

    @BeforeAll
    static void start() {
        Orchestrator.start();
        runtime = Orchestrator.anonymous().withToken(Orchestrator.admin().createToken("RUNTIME"));
    }

    @Test
    void shouldHandOutTheProgramWithItsSecrets_whenAVersionIsDeployed() {
        Scenario scenario = new Scenario();
        String secret = admin.put("/v1/secrets", Map.of("tenantId", "<default>", "name", scenario.jobType(), "value", "s3cr3t")).body().get("id").asString();
        String worker = createWorker(scenario, "JAVASCRIPT");
        String version = createVersion(worker, Map.of("sourceCode", "export default () => ({})", "secrets", Map.of("API_KEY", secret), "camundaPermissions", List.of("GET /topology")));
        build(version, "JAVASCRIPT");

        assertThat(deploy(version, Map.of()).status()).isEqualTo(200);

        // every replica learns of a deployment within a second
        JsonNode assignment = await().ignoreException(AssertionError.class).until(() -> assignment("JAVASCRIPT", version), Objects::nonNull);
        assertThat(assignment.get("desiredState").asString()).isEqualTo("RUNNING");
        JsonNode program = runtime.get(MessageFormat.format("/v1/runtime/versions/{0}/program", version)).body();
        assertThat(program.at("/secrets/API_KEY").asString()).isEqualTo("s3cr3t");
        assertThat(admin.get(MessageFormat.format("/v1/runtime/versions/{0}/program", version)).status()).isEqualTo(403);
        assertThat(admin.get(MessageFormat.format("/v1/managed-workers/versions/{0}", version)).body().toString()).doesNotContain("s3cr3t");
        JsonNode registered = runtime.post(MessageFormat.format("/v1/runtime/versions/{0}/workers", version), Map.of("workerId", scenario.jobType())).body();
        assertThat(registered.at("/subscriptions/0/poolId").asString()).isEqualTo(assignment.get("poolId").asString());
    }

    @Test
    void shouldAllowOnlyTheListedCamundaCalls_whenCodeUsesTheGateway() {
        Scenario scenario = new Scenario();
        String version = createVersion(createWorker(scenario, "JAVASCRIPT"), Map.of("sourceCode", "x", "camundaPermissions", List.of("POST /process-instances", "GET /process-instances/*")));
        String base = MessageFormat.format("/v1/runtime/versions/{0}/camunda/v2", version);

        assertThat(runtime.post(MessageFormat.format("{0}/process-instances", base), Map.of("processDefinitionId", scenario.jobType())).status()).isEqualTo(200);
        assertThat(runtime.post(MessageFormat.format("{0}/messages/publication", base), Map.of("name", "m")).status()).isEqualTo(403);
        assertThat(runtime.get("/v1/environments/default/camunda/v2/topology").status()).isEqualTo(403);
    }

    /** Camunda's API knows no job types, so such code could read and cancel every process of the tenant. */
    @Test
    void shouldRefuseCamundaPermissions_whenTheAuthorIsLimitedToAJobType() {
        Scenario scenario = new Scenario();
        String path = MessageFormat.format("/v1/managed-workers/{0}/versions", createWorker(scenario, "JAVASCRIPT"));
        Map<String, Object> grant = Map.of("role", "OPERATOR", "environment", "default", "tenantId", "<default>", "jobTypePattern", scenario.jobType());
        Api limited = Orchestrator.anonymous().withToken(admin.post("/v1/tokens", Map.of("name", scenario.jobType(), "grants", List.of(grant))).body().get("token").asString());

        assertThat(limited.post(path, Map.of("sourceCode", "x", "camundaPermissions", List.of("POST /process-instances"))).status()).isEqualTo(403);
        assertThat(limited.post(path, Map.of("sourceCode", "x")).status()).isEqualTo(201);
    }

    @Test
    void shouldStartWithoutTraffic_whenAnotherVersionIsServing() {
        Scenario scenario = new Scenario();
        String worker = createWorker(scenario, "JAVASCRIPT");
        String first = createVersion(worker, Map.of("sourceCode", "1"));
        String second = createVersion(worker, Map.of("sourceCode", "2"));
        build(first, "JAVASCRIPT");
        build(second, "JAVASCRIPT");
        String firstPool = deploy(first, Map.of()).body().get("id").asString();
        runtime.post(MessageFormat.format("/v1/runtime/versions/{0}/workers", first), Map.of("workerId", scenario.jobType()));

        String secondPool = deploy(second, Map.of()).body().get("id").asString();
        assertThat(weight(scenario, firstPool)).isEqualTo(10_000);
        assertThat(weight(scenario, secondPool)).isZero();
        assertThat(deploy(second, Map.of("weightBp", 2_500)).status()).isEqualTo(200);

        assertThat(weight(scenario, firstPool)).isEqualTo(7_500);
        assertThat(weight(scenario, secondPool)).isEqualTo(2_500);
    }

    @Test
    void shouldWaitForTheBuild_beforeAVersionCanBeDeployed() {
        Scenario scenario = new Scenario();
        String version = createVersion(createWorker(scenario, "SCALA"), Map.of("sourceCode", "object Worker"));
        assertThat(deploy(version, Map.of()).status()).isEqualTo(409);

        claim(version, "SCALA");
        String result = MessageFormat.format("/v1/runtime/builds/{0}/result", version);
        assertThat(runtime.post(result, Map.of("builderId", "someone-else", "log", "")).status()).isEqualTo(409);
        assertThat(runtime.post(result, Map.of("builderId", "b1", "artifact", Base64.getEncoder().encodeToString(new byte[] {1, 2, 3}), "log", "ok")).status()).isEqualTo(204);

        assertThat(deploy(version, Map.of()).status()).isEqualTo(200);
        assertThat(runtime.get(MessageFormat.format("/v1/runtime/versions/{0}/program", version)).body().get("artifact").asString()).isEqualTo("AQID");
    }

    @Test
    void shouldHandTheLibrariesToTheBuilder_whenAVersionImportsSome() {
        String worker = createWorker(new Scenario(), "JAVASCRIPT");
        String version = createVersion(worker, Map.of("sourceCode", "import { add } from 'date-fns'", "libraries", Map.of("date-fns", "4.1.0", "@noble/hashes", "2.0.1")));

        JsonNode task = claim(version, "JAVASCRIPT");

        assertThat(task.at("/libraries/date-fns").asString()).isEqualTo("4.1.0");
        assertThat(task.at("/libraries/@noble~1hashes").asString()).isEqualTo("2.0.1");
        String result = MessageFormat.format("/v1/runtime/builds/{0}/result", version);
        assertThat(runtime.post(result, Map.of("builderId", "b1", "log", "the registry did not answer")).status()).isEqualTo(204);
        assertThat(deploy(version, Map.of()).status()).isEqualTo(409);
        String view = MessageFormat.format("/v1/managed-workers/versions/{0}", version);
        assertThat(admin.get(view).body().get("buildStatus").asString()).isEqualTo("FAILED");
        assertThat(admin.get(view).body().get("buildLog").asString()).isEqualTo("the registry did not answer");
        assertThat(admin.post(MessageFormat.format("{0}/rebuild", view), Map.of()).status()).isEqualTo(204);
        assertThat(claim(version, "JAVASCRIPT").get("versionId").asString()).isEqualTo(version);
    }

    @Test
    void shouldAcceptMavenArtifacts_whenTheWorkerIsWrittenInScala() {
        String version = createVersion(createWorker(new Scenario(), "SCALA"), Map.of("sourceCode", "object Worker", "libraries", Map.of("org.typelevel::cats-core", "2.13.0", "com.google.guava:guava", "33.4.0-jre")));

        assertThat(claim(version, "SCALA").at("/libraries/org.typelevel::cats-core").asString()).isEqualTo("2.13.0");
    }

    @Test
    void shouldUseTheChosenBroker_orTheDefaultOne() {
        String worker = createWorker(new Scenario(), "JAVASCRIPT");
        String versions = MessageFormat.format("/v1/managed-workers/{0}/versions", worker);

        assertThat(admin.get(MessageFormat.format("/v1/managed-workers/versions/{0}", createVersion(worker, Map.of("sourceCode", "x")))).body().get("transport").asString()).isEqualTo("redis");
        assertThat(admin.post(versions, Map.of("sourceCode", "x", "transport", "redis")).status()).isBetween(200, 201);
        Api.Answer unknown = admin.post(versions, Map.of("sourceCode", "x", "transport", "kafka"));
        assertThat(unknown.status()).isEqualTo(400);
        assertThat(unknown.body().toString()).contains("kafka is not configured");
    }

    @ParameterizedTest
    @CsvSource({"JAVASCRIPT, lodash, ^4.17.21", "JAVASCRIPT, lodash, latest", "JAVASCRIPT, lodash, git+https://example.com/x.git", "JAVASCRIPT, ../lodash, 4.17.21", "JAVASCRIPT, Lodash, 4.17.21",
            "SCALA, lodash, 4.17.21", "SCALA, org.a::b, 1.+", "SCALA, org.a::b, latest.release", "SCALA, org.a::b, 1.0-SNAPSHOT", "SCALA, org.a::b, '[1.0,2.0)'", "SCALA, org.a::b:c, 1.0", "SCALA, ../a:b, 1.0"})
    void shouldRefuseALibrary_whenItsVersionIsNotExactOrItsNameIsWrong(String language, String name, String version) {
        String worker = createWorker(new Scenario(), language);

        assertThat(admin.post(MessageFormat.format("/v1/managed-workers/{0}/versions", worker), Map.of("sourceCode", "x", "libraries", Map.of(name, version))).status()).isEqualTo(400);
    }

    private static void build(String version, String language) {
        claim(version, language);
        assertThat(runtime.post(MessageFormat.format("/v1/runtime/builds/{0}/result", version), Map.of("builderId", "b1", "artifact", Base64.getEncoder().encodeToString(new byte[] {1}), "log", "ok")).status()).isEqualTo(204);
    }

    /** Takes builds until it is the turn of this one, because other tests leave some behind. */
    private static JsonNode claim(String version, String language) {
        while (true) {
            Api.Answer answer = runtime.post("/v1/runtime/builds/claim", Map.of("builderId", "b1", "language", language));
            assertThat(answer.status()).as("a build is waiting").isEqualTo(200);
            if (answer.body().get("versionId").asString().equals(version)) {
                return answer.body();
            }
        }
    }

    private String createWorker(Scenario scenario, String language) {
        return admin.post("/v1/managed-workers", Map.of("name", scenario.jobType(), "environment", "default", "tenantId", "<default>", "jobType", scenario.jobType(), "language", language)).body().get("id").asString();
    }

    private String createVersion(String worker, Map<String, Object> version) {
        return admin.post(MessageFormat.format("/v1/managed-workers/{0}/versions", worker), version).body().get("id").asString();
    }

    private Api.Answer deploy(String version, Map<String, Object> request) {
        return admin.post(MessageFormat.format("/v1/managed-workers/versions/{0}/deploy", version), request);
    }

    private static JsonNode assignment(String language, String version) {
        for (JsonNode assignment : runtime.get(MessageFormat.format("/v1/runtime/assignments?language={0}", language)).body()) {
            if (assignment.get("versionId").asString().equals(version)) {
                return assignment;
            }
        }
        throw new AssertionError("not assigned");
    }

    private static int weight(Scenario scenario, String pool) {
        for (JsonNode target : scenario.route().get("targets")) {
            if (target.get("poolId").asString().equals(pool)) {
                return target.get("weightBp").asInt();
            }
        }
        throw new AssertionError("not on the route");
    }
}
