package uz.osoncode.zeebeorch.orchestrator.feature.route.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import uz.osoncode.zeebeorch.routing.enums.TargetRole;

/** A pool in a route, with its share of the traffic in basis points. */
public record TargetDto(@NotNull UUID poolId, @NotNull TargetRole role, @Min(0) @Max(10_000) int weightBp) {
}
