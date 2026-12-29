package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto;

import java.time.Instant;
import java.util.UUID;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;

/** A managed worker in lists. */
public record ManagedWorkerView(UUID id, String name, String environment, String tenantId, String jobType, WorkerLanguage language, String description, String createdBy, Instant createdAt, int latestVersion) {
}
