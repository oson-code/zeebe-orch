package uz.osoncode.zeebeorch.orchestrator.feature.route.dto;

import java.time.Instant;
import java.util.UUID;

/** A live pin. */
public record OverrideView(UUID id, String environment, String tenantId, String jobType, String processInstanceKey, UUID poolId, boolean strict, String reason, Instant expiresAt, String createdBy) {
}
