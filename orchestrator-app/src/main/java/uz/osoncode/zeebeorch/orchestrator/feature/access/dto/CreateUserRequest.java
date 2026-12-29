package uz.osoncode.zeebeorch.orchestrator.feature.access.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.text.MessageFormat;

/** Adds a person who signs in with a password. */
public record CreateUserRequest(@NotBlank @Size(max = 128) String username, @NotBlank @Size(min = 12, max = 72) String password, @Size(max = 255) String displayName) {

    @Override
    public String toString() {
        return MessageFormat.format("CreateUserRequest[username={0}]", username);
    }
}
