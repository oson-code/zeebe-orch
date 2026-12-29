package uz.osoncode.zeebeorch.orchestrator.feature.access.dto;

import jakarta.validation.constraints.Size;

/** Changes a person. A null password keeps the current one. */
public record UpdateUserRequest(@Size(max = 255) String displayName, boolean enabled, @Size(min = 12, max = 72) String password) {

    @Override
    public String toString() {
        return "UpdateUserRequest[hidden]";
    }
}
