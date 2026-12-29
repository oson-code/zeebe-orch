package uz.osoncode.zeebeorch.orchestrator.feature.secret.dto;

import java.time.Instant;
import java.util.UUID;

/** A secret in lists. Its value is never shown again. */
public record SecretView(UUID id, String tenantId, String name, String keyId, String updatedBy, Instant updatedAt) {
}
