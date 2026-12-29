package uz.osoncode.zeebeorch.orchestrator.integration.camunda.model;

import java.util.Map;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.enums.CamundaApiRoot;

/**
 * A request for Camunda's REST API.
 *
 * @param api          which of Camunda's APIs.
 * @param method       the HTTP method.
 * @param pathAndQuery the path within that API, with the query.
 * @param headers      headers to pass on.
 * @param body         the body, possibly empty.
 */
public record CamundaRequest(CamundaApiRoot api, String method, String pathAndQuery, Map<String, String> headers, byte[] body) {
}
