package uz.osoncode.zeebeorch.orchestrator.feature.secret.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.text.MessageFormat;

/** Creates a secret, or replaces its value. */
public record SaveSecretRequest(@NotBlank String tenantId, @NotBlank @Size(max = 128) @Pattern(regexp = "[A-Za-z0-9._-]+") String name, @NotEmpty @Size(max = 65536) String value) {

    @Override
    public String toString() {
        return MessageFormat.format("SaveSecretRequest[tenantId={0}, name={1}]", tenantId, name);
    }
}
