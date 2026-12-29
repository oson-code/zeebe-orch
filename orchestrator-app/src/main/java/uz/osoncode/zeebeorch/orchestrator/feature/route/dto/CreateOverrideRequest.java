package uz.osoncode.zeebeorch.orchestrator.feature.route.dto;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

/**
 * Pins a job type, or one process instance, to a pool for a while.
 *
 * @param strict whether jobs wait for the pool rather than go elsewhere when it is unavailable; null for no.
 */
public record CreateOverrideRequest(@NotBlank String environment, @NotBlank String tenantId, @NotBlank String jobType, @Pattern(regexp = "\\d+") String processInstanceKey, @NotNull UUID poolId,
                                    Boolean strict, @NotBlank @Size(max = 512) String reason, @NotNull @Future Instant expiresAt) {

    public CreateOverrideRequest {
        strict = Boolean.TRUE.equals(strict);
    }
}
