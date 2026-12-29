package uz.osoncode.zeebeorch.spring;

import io.camunda.client.CamundaClient;
import io.camunda.client.CredentialsProvider;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.util.StringUtils;

/** Camunda's own client, on the way through the orchestrator and with the rights of this program's token. */
final class CamundaGateway implements DisposableBean {

    private final ZeebeOrchProperties properties;
    private CamundaClient client;

    CamundaGateway(ZeebeOrchProperties properties) {
        this.properties = properties;
    }

    /** @return the client, which is made when it is first needed. */
    synchronized CamundaClient client() {
        if (client == null) {
            client = CamundaClient.newClientBuilder().applyEnvironmentVariableOverrides(false).preferRestOverGrpc(true).restAddress(address()).credentialsProvider(new Token(properties)).defaultTenantId(properties.tenantId())
                    .defaultRequestTimeout(properties.timeout()).build();
        }
        return client;
    }

    private URI address() {
        return URI.create(MessageFormat.format("{0}/v1/environments/{1}/camunda", StringUtils.trimTrailingCharacter(properties.url(), '/'), URLEncoder.encode(properties.environment(), StandardCharsets.UTF_8)));
    }

    @Override
    public synchronized void destroy() {
        if (client != null) {
            client.close();
        }
    }

    /** The orchestrator knows this program by its token. Camunda's own credentials stay with the orchestrator. */
    private record Token(ZeebeOrchProperties properties) implements CredentialsProvider {

        @Override
        public void applyCredentials(CredentialsApplier applier) {
            applier.put("Authorization", MessageFormat.format("Bearer {0}", properties.token()));
            applier.put("X-Tenant-Id", properties.tenantId());
        }

        @Override
        public boolean shouldRetryRequest(StatusCode status) {
            return false;
        }

        @Override
        public String toString() {
            return "Token[hidden]";
        }
    }
}
