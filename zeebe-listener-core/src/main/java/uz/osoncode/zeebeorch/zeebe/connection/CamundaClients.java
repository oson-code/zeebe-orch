package uz.osoncode.zeebeorch.zeebe.connection;

import io.camunda.client.CamundaClient;
import io.camunda.client.CamundaClientBuilder;
import io.camunda.client.CredentialsProvider;
import java.nio.file.Path;

/** Creates Camunda clients from configuration only: environment variables of the process never change them. */
public final class CamundaClients {

    private static final int MAX_MESSAGE_BYTES = 16 * 1024 * 1024;

    private CamundaClients() {
    }

    public static CamundaClient create(CamundaEnvironment environment) {
        CamundaClientBuilder builder = CamundaClient.newClientBuilder()
                .applyEnvironmentVariableOverrides(false)
                .grpcAddress(environment.grpcAddress())
                .restAddress(environment.restAddress())
                .preferRestOverGrpc(environment.preferRest())
                .defaultRequestTimeout(environment.requestTimeout())
                .maxMessageSize(MAX_MESSAGE_BYTES);
        if (environment.physicalTenantId() != null) {
            builder.physicalTenantId(environment.physicalTenantId());
        }
        CredentialsProvider credentials = credentials(environment);
        if (credentials != null) {
            builder.credentialsProvider(credentials);
        }
        return builder.build();
    }

    static CredentialsProvider credentials(CamundaEnvironment environment) {
        CamundaEnvironment.Credentials login = environment.credentials();
        return switch (login.method()) {
            case NONE -> null;
            case BASIC -> CredentialsProvider.newBasicAuthCredentialsProviderBuilder().applyEnvironmentOverrides(false).username(login.clientId()).password(login.secret()).build();
            case OIDC -> CredentialsProvider.newCredentialsProviderBuilder().applyEnvironmentOverrides(false).clientId(login.clientId()).clientSecret(login.secret())
                    .authorizationServerUrl(login.tokenUrl()).audience(login.audience()).scope(login.scope())
                    // one file per environment, or two clusters would share a token
                    .credentialsCachePath(Path.of(System.getProperty("java.io.tmpdir"), "zeebe-orch-credentials", environment.id()).toString()).build();
        };
    }
}
