package uz.osoncode.zeebeorch.orchestrator.integration.camunda.model;

import java.io.InputStream;
import java.util.Map;

/**
 * Camunda's answer.
 *
 * @param status  the HTTP status.
 * @param headers headers to pass on.
 * @param body    the body. The receiver closes it.
 */
public record CamundaAnswer(int status, Map<String, String> headers, InputStream body) {
}
