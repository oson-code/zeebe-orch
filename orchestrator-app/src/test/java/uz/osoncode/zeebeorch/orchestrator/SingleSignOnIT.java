package uz.osoncode.zeebeorch.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.MessageFormat;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.orchestrator.support.Api;
import uz.osoncode.zeebeorch.orchestrator.support.Keycloak;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;

/** Signing in through a real identity provider, next to passwords. */
class SingleSignOnIT {

    private static final String PASSWORD = "a-long-password";

    private static Keycloak keycloak;

    @BeforeAll
    static void start() {
        keycloak = new Keycloak();
        Orchestrator.startWith(keycloak.settings());
    }

    @AfterAll
    static void stop() {
        Orchestrator.startWith(Map.of());
        keycloak.close();
    }

    @Test
    void shouldOfferBothWays_whenBothAreOn() {
        Api.Answer methods = Orchestrator.anonymous().get("/v1/auth/methods");

        assertThat(methods.body().get("basic").asBoolean()).isTrue();
        assertThat(methods.body().get("oidcUrl").asString()).isEqualTo("/oauth2/authorization/oidc");
    }

    @Test
    void shouldBeAnAdministrator_whenTheProviderGivesTheAdminRole() {
        Api ann = Orchestrator.anonymous().with("Cookie", keycloak.signIn("ann"));

        assertThat(ann.get("/v1/auth/me").body().get("name").asString()).isEqualTo("ann");
        assertThat(ann.get("/v1/users").status()).isEqualTo(200);
    }

    @Test
    void shouldHaveNoRights_untilAnAdministratorGivesThem() {
        Api bob = Orchestrator.anonymous().with("Cookie", keycloak.signIn("bob"));
        Api.Answer me = bob.get("/v1/auth/me");
        assertThat(me.body().get("name").asString()).isEqualTo("bob");
        assertThat(me.body().get("grants").isEmpty()).isTrue();
        assertThat(bob.get("/v1/secrets").status()).isEqualTo(403);

        Orchestrator.admin().post("/v1/grants", Map.of("principalType", "OIDC_SUBJECT", "principalId", me.body().get("id").asString(), "role", "VIEWER"));

        assertThat(bob.get("/v1/auth/me").body().get("grants").get(0).get("role").asString()).isEqualTo("VIEWER");
        assertThat(bob.get("/v1/users").status()).isEqualTo(403);
    }

    @Test
    void shouldAcceptAnAccessToken_whenAScriptBringsOne() {
        assertThat(Orchestrator.anonymous().withToken(keycloak.accessToken("ann")).get("/v1/users").status()).isEqualTo(200);
        assertThat(Orchestrator.anonymous().withToken(MessageFormat.format("{0}x", keycloak.accessToken("ann"))).get("/v1/users").status()).isEqualTo(401);
    }

    @Test
    void shouldCountAWrongPasswordOnce_whenSingleSignOnIsAlsoOn() {
        String username = MessageFormat.format("user-{0}", UUID.randomUUID());
        Orchestrator.admin().post("/v1/users", Map.of("username", username, "password", PASSWORD));
        Api guessing = Orchestrator.anonymous().withBasic(username, "wrong-password");

        for (int i = 0; i < 4; i++) {
            assertThat(guessing.get("/v1/auth/me").status()).isEqualTo(401);
        }

        assertThat(Orchestrator.anonymous().withBasic(username, PASSWORD).get("/v1/auth/me").status()).as("the fifth attempt").isEqualTo(200);
    }
}
