package uz.osoncode.zeebeorch.orchestrator.feature.secret.config;

import jakarta.validation.constraints.AssertTrue;
import java.text.MessageFormat;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Keys that encrypt secrets in the database.
 *
 * @param activeKey the id of the key for new secrets, or null when secrets are not used.
 * @param keys      32-byte keys in Base64, by id. Old keys stay until every secret was encrypted again.
 */
@Validated
@ConfigurationProperties("secrets")
public record SecretProperties(String activeKey, @DefaultValue Map<String, String> keys) {

    @AssertTrue(message = "secrets.active-key must name one of secrets.keys")
    public boolean isActiveKeyKnown() {
        return activeKey == null || activeKey.isBlank() || keys.containsKey(activeKey);
    }

    @Override
    public String toString() {
        return MessageFormat.format("SecretProperties[activeKey={0}]", activeKey);
    }
}
