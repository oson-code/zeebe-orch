package uz.osoncode.zeebeorch.api.lease;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

/**
 * Changes the Zeebe job itself. The orchestrator extends the job's timeout by itself, so that is rarely needed.
 *
 * @param lease     the lease.
 * @param retries   retries left, or null.
 * @param priority  a new priority, or null.
 * @param timeoutMs a new timeout counted from now, or null.
 */
public record JobChangeRequest(@Valid @NotNull Lease lease, @Positive Integer retries, Integer priority, @PositiveOrZero Long timeoutMs) {
}
