package uz.osoncode.zeebeorch.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.text.MessageFormat;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.orchestrator.support.Api;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.orchestrator.support.Scenario;

/** Publishes workers as the UI does. */
final class ManagedVersions {

    private final Api admin = Orchestrator.admin();
    private final String worker;

    ManagedVersions(Scenario scenario, String language) {
        this(scenario.jobType(), language);
    }

    ManagedVersions(String jobType, String language) {
        this.worker = idOf(admin.post("/v1/managed-workers", Map.of("name", jobType, "environment", "default", "tenantId", "<default>", "jobType", jobType, "language", language)));
    }

    /** Adds a version and waits until it is built. */
    JsonNode publish(Map<String, Object> version) {
        String id = idOf(admin.post(MessageFormat.format("/v1/managed-workers/{0}/versions", worker), version));
        return await().atMost(Duration.ofSeconds(90)).until(() -> admin.get(MessageFormat.format("/v1/managed-workers/versions/{0}", id)).body(),
                found -> Set.of("READY", "FAILED").contains(found.get("buildStatus").asString()));
    }

    /** Publishes a version and waits until it takes jobs. */
    void deploy(Map<String, Object> version) {
        JsonNode built = publish(version);
        assertThat(built.get("buildStatus").asString()).as(built.get("buildLog").asString()).isEqualTo("READY");
        String view = MessageFormat.format("/v1/managed-workers/versions/{0}", built.get("id").asString());
        assertThat(admin.post(MessageFormat.format("{0}/deploy", view), Map.of("weightBp", 10_000)).status()).isEqualTo(200);
        await().atMost(Duration.ofSeconds(20)).until(() -> admin.get(view).body().at("/pool/workers").asInt() > 0);
    }

    static String secret(Scenario scenario, String value) {
        return idOf(Orchestrator.admin().put("/v1/secrets", Map.of("tenantId", "<default>", "name", scenario.jobType(), "value", value)));
    }

    private static String idOf(Api.Answer answer) {
        assertThat(answer.status()).as(String.valueOf(answer.body())).isBetween(200, 201);
        return answer.body().get("id").asString();
    }
}
