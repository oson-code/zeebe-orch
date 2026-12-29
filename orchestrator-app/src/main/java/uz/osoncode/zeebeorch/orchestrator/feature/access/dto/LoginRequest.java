package uz.osoncode.zeebeorch.orchestrator.feature.access.dto;

import jakarta.validation.constraints.NotBlank;
import java.text.MessageFormat;

/** Signs a person in. */
public record LoginRequest(@NotBlank String username, @NotBlank String password) {

    @Override
    public String toString() {
        return MessageFormat.format("LoginRequest[username={0}]", username);
    }
}
