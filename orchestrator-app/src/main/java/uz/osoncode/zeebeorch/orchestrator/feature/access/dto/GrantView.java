package uz.osoncode.zeebeorch.orchestrator.feature.access.dto;

import java.time.Instant;
import java.util.UUID;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.PrincipalType;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;

/** A permission in lists. */
public record GrantView(UUID id, PrincipalType principalType, String principalId, Role role, String environment, String tenantId, String jobTypePattern, String createdBy, Instant createdAt) {
}
