package uz.osoncode.zeebeorch.orchestrator.feature.gateway.service;

import uz.osoncode.zeebeorch.orchestrator.integration.camunda.model.CamundaRequest;

/**
 * A call through the gateway.
 *
 * @param environment    the Camunda environment.
 * @param tenantId       the tenant to act for, or null for the whole environment.
 * @param idempotencyKey the caller's key, or null.
 * @param path           the path within Camunda's API, without the query.
 * @param request        what to send.
 */
public record GatewayCall(String environment, String tenantId, String idempotencyKey, String path, CamundaRequest request) {
}
