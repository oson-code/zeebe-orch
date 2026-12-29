package uz.osoncode.zeebeorch.api.lease;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/** Claims a job, or extends the claim. */
public record LeaseHeartbeatRequest(@Valid @NotNull Lease lease) {
}
