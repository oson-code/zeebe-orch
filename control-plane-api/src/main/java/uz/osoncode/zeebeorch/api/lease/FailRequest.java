package uz.osoncode.zeebeorch.api.lease;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import uz.osoncode.zeebeorch.api.answer.Failure;

/** Reports a technical failure. */
public record FailRequest(@Valid @NotNull Lease lease, @Valid @NotNull Failure failure) {
}
