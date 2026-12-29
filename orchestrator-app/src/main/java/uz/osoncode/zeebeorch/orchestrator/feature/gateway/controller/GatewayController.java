package uz.osoncode.zeebeorch.orchestrator.feature.gateway.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.gateway.config.GatewayProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.gateway.service.GatewayCall;
import uz.osoncode.zeebeorch.orchestrator.feature.gateway.service.GatewayService;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.api.CamundaActor;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.api.ManagedWorkerApi;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.enums.CamundaApiRoot;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.model.CamundaAnswer;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.model.CamundaRequest;

/** Mirrors Camunda's REST APIs below {@code /v1/environments/<name>/camunda}. */
@RestController
@RequiredArgsConstructor
public class GatewayController {

    /** Names the tenant a caller acts for. Needed by callers whose permissions are limited to a tenant. */
    public static final String TENANT_HEADER = "X-Tenant-Id";

    private static final String PREFIX = "/camunda";
    private static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final String CONTENT_POLICY = "Content-Security-Policy";
    private static final List<String> PASSED_ON = List.of(HttpHeaders.CONTENT_TYPE, HttpHeaders.ACCEPT);

    private final GatewayService gateway;
    private final ManagedWorkerApi versions;
    private final GatewayProperties properties;

    @RequestMapping("/v1/environments/{environment}/camunda/v2/**")
    public void call(Caller caller, @PathVariable String environment, HttpServletRequest request, HttpServletResponse response) throws IOException {
        write(gateway.call(caller, read(request, CamundaApiRoot.ENGINE, environment, request.getHeader(TENANT_HEADER))), response);
    }

    /** Administration of the whole cluster. It knows no tenants, so a caller limited to one is refused. */
    @RequestMapping("/v1/environments/{environment}/camunda/cluster/v2/**")
    public void callCluster(Caller caller, @PathVariable String environment, HttpServletRequest request, HttpServletResponse response) throws IOException {
        write(gateway.call(caller, read(request, CamundaApiRoot.CLUSTER, environment, null)), response);
    }

    /** The same for code written in the UI, limited to what its version may call. */
    @RequestMapping("/v1/runtime/versions/{versionId}/camunda/v2/**")
    public void callForVersion(Caller caller, @PathVariable UUID versionId, HttpServletRequest request, HttpServletResponse response) throws IOException {
        CamundaActor actor = versions.requireCamundaCall(caller, versionId, request.getMethod(), pathOf(request, CamundaApiRoot.ENGINE));
        write(gateway.call(actor.caller(), read(request, CamundaApiRoot.ENGINE, actor.environment(), actor.tenantId())), response);
    }

    private GatewayCall read(HttpServletRequest request, CamundaApiRoot api, String environment, String tenantId) throws IOException {
        String path = pathOf(request, api);
        String pathAndQuery = request.getQueryString() == null ? path : MessageFormat.format("{0}?{1}", path, request.getQueryString());
        Map<String, String> headers = new TreeMap<>();
        PASSED_ON.stream().filter(name -> request.getHeader(name) != null).forEach(name -> headers.put(name, request.getHeader(name)));
        return new GatewayCall(environment, tenantId, request.getHeader(IDEMPOTENCY_HEADER), path, new CamundaRequest(api, request.getMethod(), pathAndQuery, headers, readBody(request)));
    }

    /** The raw path, so that encoded characters in ids arrive in Camunda unchanged. */
    private static String pathOf(HttpServletRequest request, CamundaApiRoot api) {
        String prefix = MessageFormat.format("{0}{1}", PREFIX, api.path());
        return request.getRequestURI().substring(request.getRequestURI().indexOf(prefix) + prefix.length());
    }

    private byte[] readBody(HttpServletRequest request) throws IOException {
        byte[] body = request.getInputStream().readNBytes(properties.maxBody() + 1);
        if (body.length > properties.maxBody()) {
            throw OrchestratorException.invalid(MessageFormat.format("the body is larger than {0,number,#} bytes", properties.maxBody()));
        }
        return body;
    }

    private static void write(CamundaAnswer answer, HttpServletResponse response) throws IOException {
        response.setStatus(answer.status());
        answer.headers().forEach(response::setHeader);
        // a stored document could be a web page, and it must not act as the person who opens it
        response.setHeader(CONTENT_POLICY, "sandbox; default-src 'none'");
        try (InputStream body = answer.body()) {
            body.transferTo(response.getOutputStream());
        }
    }
}
