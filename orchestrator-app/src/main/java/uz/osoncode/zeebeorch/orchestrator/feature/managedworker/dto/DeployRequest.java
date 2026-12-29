package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * Deploys a version.
 *
 * @param weightBp its share of the traffic in basis points. Null gives it everything when nothing else serves the job type, and nothing otherwise.
 */
public record DeployRequest(@Min(0) @Max(10_000) Integer weightBp) {
}
