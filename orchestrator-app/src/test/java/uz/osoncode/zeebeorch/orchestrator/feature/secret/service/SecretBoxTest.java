package uz.osoncode.zeebeorch.orchestrator.feature.secret.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.config.SecretProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.entity.SealedSecret;

class SecretBoxTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);
    private static final String OTHER_KEY = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    private final SecretBox box = new SecretBox(new SecretProperties("k2", Map.of("k1", KEY, "k2", OTHER_KEY)));

    @Test
    void shouldOpenWhatItSealed_whenNothingWasChanged() {
        SecretBox.Sealed sealed = box.seal("tenant", "name", "välue");

        assertThat(sealed.keyId()).isEqualTo("k2");
        assertThat(box.open(stored("tenant", "name", sealed))).isEqualTo("välue");
        assertThat(box.seal("tenant", "name", "välue").cipherText()).isNotEqualTo(sealed.cipherText());
    }

    @Test
    void shouldStillOpenOldSecrets_whenTheActiveKeyChanged() {
        SecretBox.Sealed old = new SecretBox(new SecretProperties("k1", Map.of("k1", KEY))).seal("tenant", "name", "value");

        assertThat(box.open(stored("tenant", "name", old))).isEqualTo("value");
    }

    @Test
    void shouldRefuse_whenARowWasMovedToAnotherTenantOrName() {
        SecretBox.Sealed sealed = box.seal("tenant", "name", "value");

        assertThatThrownBy(() -> box.open(stored("other", "name", sealed))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> box.open(stored("tenant", "other", sealed))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldRefuse_whenNoUsableKeyIsConfigured() {
        assertThatThrownBy(() -> new SecretBox(new SecretProperties(null, Map.of())).seal("t", "n", "v")).isInstanceOf(OrchestratorException.class);
        assertThatThrownBy(() -> new SecretBox(new SecretProperties("k", Map.of("k", "c2hvcnQ=")))).isInstanceOf(IllegalArgumentException.class);
    }

    private static SealedSecret stored(String tenant, String name, SecretBox.Sealed sealed) {
        return new SealedSecret(UUID.randomUUID(), tenant, name, sealed.keyId(), sealed.nonce(), sealed.cipherText());
    }
}
