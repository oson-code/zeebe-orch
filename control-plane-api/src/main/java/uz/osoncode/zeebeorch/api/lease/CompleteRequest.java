package uz.osoncode.zeebeorch.api.lease;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import uz.osoncode.zeebeorch.api.answer.Completion;

/** Finishes a job. */
public record CompleteRequest(@Valid @NotNull Lease lease, @Valid @NotNull Completion result) {
}
