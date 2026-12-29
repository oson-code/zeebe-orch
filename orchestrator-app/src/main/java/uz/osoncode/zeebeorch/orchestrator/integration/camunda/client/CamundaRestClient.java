package uz.osoncode.zeebeorch.orchestrator.integration.camunda.client;

import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.config.CamundaProperties;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.enums.CamundaApiRoot;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.exception.CamundaUnavailableException;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.mapper.CamundaSettingsMapper;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.model.CamundaAnswer;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.model.CamundaRequest;
import uz.osoncode.zeebeorch.zeebe.connection.CamundaConnection;
import uz.osoncode.zeebeorch.zeebe.connection.CamundaEnvironment;

/** Passes requests on to Camunda's REST API with our credentials. */
@Component
public class CamundaRestClient implements DisposableBean {

    /** Answer headers that callers may see. */
    private static final List<String> PASSED_BACK = List.of("content-type", "content-disposition", "location");

    /** One address with one sign-in. */
    private record Access(URI base, Duration timeout, CamundaConnection.Login login) {
    }

    private final Map<String, Access> environments = new HashMap<>();
    private final Map<String, Access> clusters = new HashMap<>();
    private final Map<String, Map<String, Access>> tenants = new HashMap<>();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();

    public CamundaRestClient(CamundaProperties properties, CamundaSettingsMapper mapper) {
        properties.environments().forEach((id, settings) -> {
            environments.put(id, access(mapper.toEnvironment(id, settings, settings.auth()), settings.gatewayTimeout()));
            CamundaEnvironment cluster = mapper.toEnvironment(MessageFormat.format("{0}.cluster", id), settings, settings.clusterAuth() == null ? settings.auth() : settings.clusterAuth());
            clusters.put(id, new Access(CamundaConnection.clusterBase(cluster), settings.gatewayTimeout(), new CamundaConnection.Login(cluster)));
            tenants.put(id, settings.tenants().entrySet().stream()
                    .collect(Collectors.toMap(Map.Entry::getKey, entry -> access(mapper.toEnvironment(MessageFormat.format("{0}.{1}", id, entry.getKey()), settings, entry.getValue()), settings.gatewayTimeout()))));
        });
    }

    /** @return whether a tenant has its own sign-in. */
    public boolean hasTenantLogin(String environment, String tenantId) {
        return tenants.getOrDefault(environment, Map.of()).containsKey(tenantId);
    }

    /**
     * Sends a request and waits for the answer.
     *
     * @param tenantId whose sign-in to use, or null for that of the environment.
     * @throws CamundaUnavailableException when there is no answer.
     */
    public CamundaAnswer send(String environment, String tenantId, CamundaRequest request) {
        Access access = access(environment, tenantId, request.api());
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(MessageFormat.format("{0}{1}{2}", access.base(), request.api().path(), request.pathAndQuery()))).timeout(access.timeout())
                .method(request.method(), request.body().length == 0 ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(request.body()));
        request.headers().forEach(builder::header);
        try {
            access.login().headers().forEach(builder::setHeader);
        } catch (RuntimeException e) {
            throw new CamundaUnavailableException("could not sign in to Camunda", true, e);
        }
        try {
            HttpResponse<InputStream> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
            Map<String, String> headers = new TreeMap<>();
            PASSED_BACK.forEach(name -> response.headers().firstValue(name).ifPresent(value -> headers.put(name, value)));
            return new CamundaAnswer(response.statusCode(), headers, response.body());
        } catch (ConnectException | HttpConnectTimeoutException e) {
            throw new CamundaUnavailableException("Camunda cannot be reached", true, e);
        } catch (IOException e) {
            throw new CamundaUnavailableException("Camunda did not answer, so it is unknown whether the request took effect", false, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CamundaUnavailableException("the request was interrupted", false, e);
        }
    }

    @Override
    public void destroy() {
        http.close();
    }

    private Access access(String environment, String tenantId, CamundaApiRoot api) {
        if (api == CamundaApiRoot.CLUSTER) {
            return clusters.get(environment);
        }
        return tenantId == null ? environments.get(environment) : tenants.get(environment).get(tenantId);
    }

    private static Access access(CamundaEnvironment environment, Duration timeout) {
        return new Access(CamundaConnection.restBase(environment), timeout, new CamundaConnection.Login(environment));
    }
}
