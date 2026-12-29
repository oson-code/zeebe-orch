package uz.osoncode.zeebeorch.zeebe.connection;

import java.net.URI;
import java.time.Duration;
import uz.osoncode.zeebeorch.zeebe.enums.CamundaAuth;

/**
 * One Camunda cluster, or one physical tenant within it.
 *
 * @param id               the name used in routes and URLs.
 * @param grpcAddress      Zeebe's gRPC address.
 * @param restAddress      the Orchestration Cluster REST address.
 * @param preferRest       whether jobs use REST, which also reports the root process instance. Streaming always needs gRPC.
 * @param leases           whether to use native job leases (Camunda 8.10 and later).
 * @param physicalTenantId the physical tenant, or null for the default one.
 * @param credentials      how to sign in.
 * @param requestTimeout   the limit of one command.
 */
public record CamundaEnvironment(String id, URI grpcAddress, URI restAddress, boolean preferRest, boolean leases, String physicalTenantId,
                                 Credentials credentials, Duration requestTimeout) {

    /**
     * How to sign in.
     *
     * @param method   the method.
     * @param clientId the user name or OIDC client id.
     * @param secret   the password or client secret.
     * @param tokenUrl the OIDC token address, or null.
     * @param audience the OIDC audience, or null.
     * @param scope    the OIDC scope, or null.
     */
    public record Credentials(CamundaAuth method, String clientId, String secret, String tokenUrl, String audience, String scope) {

        public static final Credentials NONE = new Credentials(CamundaAuth.NONE, null, null, null, null, null);

        @Override
        public String toString() {
            return java.text.MessageFormat.format("Credentials[method={0}, clientId={1}]", method, clientId);
        }
    }
}
