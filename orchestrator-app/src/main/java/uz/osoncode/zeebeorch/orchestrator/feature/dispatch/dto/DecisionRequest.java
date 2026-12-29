package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;
import uz.osoncode.zeebeorch.ledger.enums.HoldDecision;

/**
 * Decides about a held job.
 *
 * @param decision  RERUN runs it again, COMPLETE finishes it with the given variables, FAIL leaves it as an incident.
 * @param variables the result for COMPLETE.
 * @param reason    why, for the audit log.
 */
public record DecisionRequest(@NotNull HoldDecision decision, Map<String, Object> variables, @NotBlank @Size(max = 512) String reason) {
}
