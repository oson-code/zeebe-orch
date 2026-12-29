package uz.osoncode.zeebeorch.api.lease;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * The worker stopped in the middle and cannot say what happened. The job is held for a person, or runs again when its type
 * is marked safe to repeat.
 *
 * @param lease  the lease.
 * @param reason shown to the person who decides.
 */
public record AbandonRequest(@NotNull @Valid Lease lease, String reason) {
}
