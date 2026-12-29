package uz.osoncode.zeebeorch.api.lease;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;

/**
 * Asks whether to do a step that must happen once.
 *
 * @param lease      the lease.
 * @param beginToken a random value. Repeat it when repeating a call that got no answer.
 */
public record EffectBeginRequest(@Valid @NotNull Lease lease, @NotBlank String beginToken) {
}
