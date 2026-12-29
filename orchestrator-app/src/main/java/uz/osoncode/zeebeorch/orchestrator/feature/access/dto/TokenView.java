package uz.osoncode.zeebeorch.orchestrator.feature.access.dto;

import java.time.Instant;
import java.util.UUID;

/** A token in lists. Its secret part is shown once, when it is created. */
public record TokenView(UUID id, String name, String prefix, Instant expiresAt, Instant revokedAt, Instant lastUsedAt, String createdBy, Instant createdAt) {
}
