package uz.osoncode.zeebeorch.api.lease;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/** Declares that a started step certainly did not happen. */
public record EffectReleaseRequest(@Valid @NotNull Lease lease) {
}
