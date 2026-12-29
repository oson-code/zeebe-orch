package uz.osoncode.zeebeorch.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.MessageFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.orchestrator.support.Api;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;

/** Who may sign in, and what they may see and do. */
class AccessIT {

    private static final String PASSWORD = "a-long-password";

    private final Api admin = Orchestrator.admin();

    @BeforeAll
    static void start() {
        Orchestrator.start();
    }

    @Test
    void shouldRefuseEverything_whenNobodySignedIn() {
        Api anonymous = Orchestrator.anonymous();

        for (String path : List.of("/v1/users", "/v1/workers", "/v1/routes", "/v1/dispatches", "/v1/secrets", "/v1/system", "/v1/environments/default/camunda/v2/topology", "/v1/runtime/assignments?language=JAVASCRIPT")) {
            Api.Answer answer = anonymous.get(path);
            assertThat(answer.status()).as(path).isEqualTo(401);
            assertThat(answer.code()).as(path).isEqualTo("UNAUTHENTICATED");
        }
        assertThat(anonymous.get("/v1/auth/methods").body().get("basic").asBoolean()).isTrue();
    }

    @Test
    void shouldServeTheTextsOfTheUi_toEveryone() {
        Api anonymous = Orchestrator.anonymous();

        assertThat(anonymous.get("/v1/translations/languages").body().valueStream().map(language -> language.get("code").asString())).containsExactly("uz", "ru", "en");
        assertThat(anonymous.get("/v1/translations?locale=ru").body().get("d.menu.jobs").asString()).isEqualTo("Задания");
        assertThat(anonymous.get("/v1/translations?locale=xx&namespace=dashboard").body().isEmpty()).isTrue();
    }

    @Test
    void shouldKeepASession_whenSignedInWithAPassword() {
        String username = createUser("VIEWER", null);

        Api.Answer login = Orchestrator.anonymous().with("X-XSRF-TOKEN", csrf()).with("Cookie", MessageFormat.format("XSRF-TOKEN={0}", csrf)).post("/v1/auth/login", Map.of("username", username, "password", PASSWORD));

        assertThat(login.status()).isEqualTo(200);
        String cookie = login.headers().allValues("set-cookie").stream().filter(value -> value.startsWith("ZEEBE_ORCH_SESSION=")).findFirst().orElseThrow();
        assertThat(cookie).contains("HttpOnly").contains("SameSite=Lax");
        String session = cookie.substring(0, cookie.indexOf(';'));
        assertThat(Orchestrator.anonymous().with("Cookie", session).get("/v1/auth/me").body().get("name").asString()).isEqualTo(username);
        Api withoutCsrf = Orchestrator.anonymous().with("Cookie", session);
        assertThat(withoutCsrf.post("/v1/auth/logout", null).status()).isEqualTo(403);
        Api withCsrf = Orchestrator.anonymous().with("X-XSRF-TOKEN", csrf).with("Cookie", MessageFormat.format("{0}; XSRF-TOKEN={1}", session, csrf));
        assertThat(withCsrf.post("/v1/auth/logout", null).status()).isEqualTo(204);
        assertThat(Orchestrator.anonymous().with("Cookie", session).get("/v1/auth/me").status()).isEqualTo(401);
    }

    @Test
    void shouldLockTheUser_whenPasswordsAreGuessed() {
        String username = createUser("VIEWER", null);
        Api guessing = Orchestrator.anonymous().withBasic(username, "wrong-password");

        for (int i = 0; i < 5; i++) {
            assertThat(guessing.get("/v1/auth/me").status()).isEqualTo(401);
        }

        assertThat(Orchestrator.anonymous().withBasic(username, PASSWORD).get("/v1/auth/me").status()).isEqualTo(401);
    }

    /** BCrypt refuses to hash more than 72 bytes, which must not show who has an account. */
    @Test
    void shouldAnswerTheSame_whetherTheUserExistsOrNot() {
        String longPassword = "x".repeat(100);

        Api.Answer known = Orchestrator.anonymous().withBasic(createUser("VIEWER", null), longPassword).get("/v1/auth/me");
        Api.Answer unknown = Orchestrator.anonymous().withBasic("nobody-has-this-name", longPassword).get("/v1/auth/me");

        assertThat(known.status()).isEqualTo(401);
        assertThat(unknown.status()).isEqualTo(401);
        assertThat(unknown.body().get("message")).isEqualTo(known.body().get("message"));
    }

    @Test
    void shouldRefuseAPassword_whenItsLettersNeedTooManyBytes() {
        Api.Answer answer = admin.post("/v1/users", Map.of("username", "cyrillic", "password", "\u043f".repeat(40)));

        assertThat(answer.status()).isEqualTo(400);
        assertThat(answer.body().get("message").asString()).contains("72 bytes");
    }

    @Test
    void shouldRefuseAValue_whenItCannotBeStored() {
        Api.Answer answer = admin.post("/v1/users", Map.of("username", "with\u0000nul", "password", PASSWORD));

        assertThat(answer.status()).isEqualTo(400);
        assertThat(answer.code()).isEqualTo("INVALID_REQUEST");
    }

    @Test
    void shouldLimitAUserToTheirGrant_whenItNamesOneTenant() {
        String username = createUser("OPERATOR", "tenant-a");
        Api operator = Orchestrator.anonymous().withBasic(username, PASSWORD);

        assertThat(operator.put("/v1/secrets", Map.of("tenantId", "tenant-a", "name", "key", "value", "v")).status()).isEqualTo(200);
        assertThat(operator.put("/v1/secrets", Map.of("tenantId", "tenant-b", "name", "key", "value", "v")).status()).isEqualTo(403);
        assertThat(operator.get("/v1/users").status()).isEqualTo(403);
        assertThat(operator.post("/v1/tokens", Map.of("name", "mine", "grants", List.of(Map.of("role", "ADMIN")))).status()).isEqualTo(403);
        assertThat(operator.get("/v1/environments/default/camunda/v2/topology").status()).isEqualTo(403);
    }

    @Test
    void shouldRefuseAToken_whenItWasRevoked() {
        Api.Answer created = admin.post("/v1/tokens", Map.of("name", "short", "grants", List.of(Map.of("role", "VIEWER"))));
        Api api = Orchestrator.anonymous().withToken(created.body().get("token").asString());
        assertThat(api.get("/v1/auth/me").status()).isEqualTo(200);

        assertThat(admin.send("DELETE", MessageFormat.format("/v1/tokens/{0}", created.body().get("id").asString()), null).status()).isEqualTo(204);

        assertThat(api.get("/v1/auth/me").status()).isEqualTo(401);
        assertThat(admin.get("/v1/tokens").body().toString()).doesNotContain(created.body().get("token").asString());
    }

    @Test
    void shouldAcceptTheRuntimes_whenTheirTokenIsInTheSettings() {
        String first = "zo_first-0123456789012345678901234567";
        String second = "zo_second-012345678901234567890123456";
        try {
            Orchestrator.startWith(Map.of("access.runtime-token", first));
            assertThat(assignments(first)).isEqualTo(200);

            Orchestrator.startWith(Map.of("access.runtime-token", second));
            assertThat(assignments(second)).isEqualTo(200);
            assertThat(assignments(first)).as("the replaced token").isEqualTo(401);
        } finally {
            Orchestrator.startWith(Map.of());
        }
    }

    private static int assignments(String token) {
        return Orchestrator.anonymous().withToken(token).get("/v1/runtime/assignments?language=JAVASCRIPT").status();
    }

    @Test
    void shouldNameTheWrongField_whenARequestIsIncomplete() {
        Api.Answer missingNumber = admin.post("/v1/workers/w/heartbeat", Map.of());
        Api.Answer missingText = admin.post("/v1/workers/register", Map.of("workerId", "w", "environment", "default", "jobTypes", List.of(Map.of("jobType", "x"))));

        assertThat(missingNumber.status()).isEqualTo(400);
        assertThat(missingNumber.body().get("fields").has("ownerEpoch")).isTrue();
        assertThat(missingText.status()).isEqualTo(400);
        assertThat(missingText.body().get("fields").has("tenantId")).isTrue();
    }

    @Test
    void shouldRefuseAPermission_whenItsLimitIsMistyped() {
        Map<String, Object> token = Map.of("name", "mistyped", "grants", List.of(Map.of("role", "WORKER", "jobType", "charge-card")));

        Api.Answer answer = admin.post("/v1/tokens", token);

        assertThat(answer.status()).isEqualTo(400);
        assertThat(answer.body().get("fields").get("grants[0].jobType").asString()).isEqualTo("is unknown");
        assertThat(admin.get("/v1/tokens").body().valueStream().map(known -> known.get("name").asString())).doesNotContain("mistyped");
    }

    @Test
    void shouldAcceptUnknownFields_fromANewerWorker() {
        Api worker = Orchestrator.anonymous().withToken(admin.createToken("WORKER"));

        Api.Answer answer = worker.post("/v1/workers/register", Map.of("workerId", "newer-worker", "environment", "default", "tenantId", "<default>", "madeUp", true,
                "jobTypes", List.of(Map.of("jobType", "newer-worker", "madeUp", 1))));

        assertThat(answer.status()).as("%s", answer.body()).isEqualTo(200);
    }

    @Test
    void shouldNeverShowASecretAgain_whenItWasSaved() {
        Api.Answer saved = admin.put("/v1/secrets", Map.of("tenantId", "<default>", "name", "bank-key", "value", "s3cr3t-value"));

        assertThat(saved.status()).isEqualTo(200);
        assertThat(admin.get("/v1/secrets").body().toString()).contains("bank-key").doesNotContain("s3cr3t-value");
        assertThat(admin.get("/v1/audit").body().toString()).contains("SECRET_SAVED").doesNotContain("s3cr3t-value");
    }

    private String createUser(String role, String tenantId) {
        String username = MessageFormat.format("user-{0}", UUID.randomUUID());
        String id = admin.post("/v1/users", Map.of("username", username, "password", PASSWORD)).body().get("id").asString();
        Map<String, Object> grant = new HashMap<>(Map.of("principalType", "USER", "principalId", id, "role", role));
        grant.put("tenantId", tenantId);
        assertThat(admin.post("/v1/grants", grant).status()).isEqualTo(201);
        return username;
    }

    private String csrf;

    private String csrf() {
        csrf = Orchestrator.anonymous().get("/v1/auth/methods").headers().allValues("set-cookie").stream().filter(value -> value.startsWith("XSRF-TOKEN=")).findFirst().orElseThrow().split("[=;]")[1];
        return csrf;
    }
}
