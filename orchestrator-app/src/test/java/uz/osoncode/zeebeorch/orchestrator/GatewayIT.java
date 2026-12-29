package uz.osoncode.zeebeorch.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import uz.osoncode.zeebeorch.orchestrator.support.Api;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.orchestrator.support.Scenario;

/** Camunda's own API, reached through the orchestrator. */
class GatewayIT {

    private static final String CAMUNDA = "/v1/environments/default/camunda/v2";

    private final Api admin = Orchestrator.admin();

    @BeforeAll
    static void start() {
        Orchestrator.start();
    }

    @Test
    void shouldStartOneProcess_whenTheSameCommandIsSentTwice() {
        Scenario scenario = new Scenario();
        Api once = admin.with("Idempotency-Key", UUID.randomUUID().toString());
        Map<String, Object> command = Map.of("processDefinitionId", scenario.jobType(), "variables", Map.of("n", 1));

        Api.Answer first = once.post(path("/process-instances"), command);
        Api.Answer second = once.post(path("/process-instances"), command);
        Api.Answer different = once.post(path("/process-instances"), Map.of("processDefinitionId", scenario.jobType()));

        assertThat(first.status()).isEqualTo(200);
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(different.status()).isEqualTo(409);
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(admin.post(path("/process-instances/search"), Map.of("filter", Map.of("processDefinitionId", scenario.jobType()))).body()
                .at("/page/totalItems").asInt()).isEqualTo(1));
    }

    @ParameterizedTest
    @CsvSource({"POST,/jobs/activation", "POST,/jobs/1/completion", "POST,/jobs/1/failure", "POST,/jobs/1/error", "POST,/jobs/1/something-new", "GET,/secrets/list", "POST,/secrets/resolve", "PUT,/clock",
            "POST,/users", "DELETE,/tenants/a", "POST,/j%6Fbs/activation", "POST,/jobs//activation", "POST,/x/../jobs/activation", "POST,/jobs/activation/", "POST,/jobs;a=b/activation"})
    void shouldRefuse_whenACallCouldRunAJobTwiceOrIsClosed(String method, String path) {
        Api.Answer answer = admin.send(method, path(path), Map.of());

        assertThat(answer.status()).as(answer.body().toString()).isIn(400, 403, 404);
        assertThat(answer.body().has("code")).as("refused here, not by Camunda").isTrue();
    }

    @Test
    void shouldLetViewersReadButNotChange_whenTheyUseTheGateway() {
        Api viewer = Orchestrator.anonymous().withToken(admin.createToken("VIEWER"));

        assertThat(viewer.get(path("/topology")).status()).isEqualTo(200);
        assertThat(viewer.post(path("/process-definitions/search"), Map.of()).status()).isEqualTo(200);
        assertThat(viewer.post(path("/variables/search"), Map.of()).status()).isEqualTo(403);
        assertThat(viewer.post(path("/process-instances"), Map.of("processDefinitionId", "x")).status()).isEqualTo(403);
        assertThat(viewer.get("/v1/environments/nowhere/camunda/v2/topology").status()).isEqualTo(404);
    }

    /** Asking for "1*", then "12*" and so on would give a value away step by step. */
    @Test
    void shouldNotLetViewersSearchByVariables() {
        Api viewer = Orchestrator.anonymous().withToken(admin.createToken("VIEWER"));
        Map<String, Object> search = Map.of("filter", Map.of("variables", List.of(Map.of("name", "card", "value", Map.of("$like", "1*")))));

        assertThat(viewer.post(path("/process-instances/search"), Map.of()).status()).isEqualTo(200);
        assertThat(viewer.post(path("/process-instances/search"), search).status()).isEqualTo(403);
        assertThat(viewer.post(path("/message-subscriptions/search"), Map.of()).status()).isEqualTo(403);
        assertThat(admin.post(path("/process-instances/search"), search).status()).isEqualTo(200);
    }

    @Test
    void shouldKeepBrowsersFromRunningScripts_inWhatCamundaReturns() {
        assertThat(admin.get(path("/topology")).headers().allValues("Content-Security-Policy")).anySatisfy(policy -> assertThat(policy).contains("sandbox"));
    }

    @Test
    void shouldPassCamundasAnswerOn_whenItRefuses() {
        Api.Answer answer = admin.post(path("/process-instances"), Map.of("processDefinitionId", "does-not-exist"));

        assertThat(answer.status()).isEqualTo(404);
        assertThat(answer.body().get("title").asString()).isEqualTo("NOT_FOUND");
    }

    private static String path(String path) {
        return MessageFormat.format("{0}{1}", CAMUNDA, path);
    }
}
