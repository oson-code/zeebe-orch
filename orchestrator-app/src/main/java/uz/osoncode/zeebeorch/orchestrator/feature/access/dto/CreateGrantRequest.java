package uz.osoncode.zeebeorch.orchestrator.feature.access.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.PrincipalType;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;

/** Gives a principal a role. Null limits mean "all". */
public record CreateGrantRequest(@NotNull PrincipalType principalType, @NotBlank String principalId, @NotNull Role role, String environment, String tenantId, String jobTypePattern) {
}
