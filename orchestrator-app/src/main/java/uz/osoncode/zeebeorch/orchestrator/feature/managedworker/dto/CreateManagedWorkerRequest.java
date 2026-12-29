package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;

/** Adds a worker that will be written in the UI. */
public record CreateManagedWorkerRequest(@NotBlank @Size(max = 255) String name, @NotBlank String environment, @NotBlank String tenantId, @NotBlank String jobType, @NotNull WorkerLanguage language,
                                         @Size(max = 1024) String description) {
}
