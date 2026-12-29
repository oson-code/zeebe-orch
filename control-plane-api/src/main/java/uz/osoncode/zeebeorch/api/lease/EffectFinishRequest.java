package uz.osoncode.zeebeorch.api.lease;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/** Stores the result of a step, any JSON value or null. */
public record EffectFinishRequest(@Valid @NotNull Lease lease, Object result) {
}
