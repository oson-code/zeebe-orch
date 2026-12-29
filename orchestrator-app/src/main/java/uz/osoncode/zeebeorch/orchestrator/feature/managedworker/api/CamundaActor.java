package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.api;

import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;

/**
 * On whose behalf a managed version calls Camunda.
 *
 * @param caller      the version as a caller.
 * @param environment its environment.
 * @param tenantId    its tenant.
 */
public record CamundaActor(Caller caller, String environment, String tenantId) {
}
