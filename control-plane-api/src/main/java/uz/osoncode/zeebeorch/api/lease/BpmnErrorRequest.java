package uz.osoncode.zeebeorch.api.lease;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import uz.osoncode.zeebeorch.api.answer.BusinessError;

/** Reports a BPMN error. */
public record BpmnErrorRequest(@Valid @NotNull Lease lease, @Valid @NotNull BusinessError error) {
}
