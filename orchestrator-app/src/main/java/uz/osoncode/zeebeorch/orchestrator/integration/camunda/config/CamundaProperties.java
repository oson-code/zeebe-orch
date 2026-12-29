package uz.osoncode.zeebeorch.orchestrator.integration.camunda.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.enums.GatewayArea;
import uz.osoncode.zeebeorch.zeebe.enums.CamundaAuth;

/**
 * The Camunda environments.
 *
 * @param environments the environments by name.
 */
@Validated
@ConfigurationProperties("services.camunda")
public record CamundaProperties(@NotEmpty Map<String, @Valid Environment> environments) {

    /**
     * One cluster, or one physical tenant within it.
     *
     * @param grpcAddress      Zeebe's gRPC address.
     * @param restAddress      the Orchestration Cluster REST address.
     * @param preferRest       whether to fetch jobs over REST, which reports more about a job than gRPC.
     * @param leases           whether to use native job leases. Turn this off when other workers share job types here.
     * @param physicalTenantId the physical tenant, or null for the default one.
     * @param requestTimeout   the limit of one of the orchestrator's own commands.
     * @param gatewayTimeout   the limit of one call through the gateway. Callers may start a process and wait for its result, so this must be longer than such a process takes.
     * @param auth             how to sign in.
     * @param clusterAuth      a different sign-in for Camunda's cluster administration, which has its own users. Without it, {@code auth} is used.
     * @param tenants          a different sign-in per tenant for the Camunda gateway, so that Camunda itself keeps tenants apart.
     * @param operateUrl       where people open Operate, or null.
     * @param gatewayAreas     sensitive parts of Camunda's API to open in the gateway. All are closed by default.
     */
    public record Environment(@NotNull URI grpcAddress, @NotNull URI restAddress, @DefaultValue("true") boolean preferRest, @DefaultValue("true") boolean leases,
                              String physicalTenantId, @DefaultValue("10s") Duration requestTimeout, @DefaultValue("2m") Duration gatewayTimeout, @Valid @DefaultValue Auth auth, @Valid Auth clusterAuth, @DefaultValue Map<String, @Valid Auth> tenants, String operateUrl, @DefaultValue Set<GatewayArea> gatewayAreas) {
    }

    /**
     * How to sign in to Camunda.
     *
     * @param method   {@code none}, {@code basic} or {@code oidc}.
     * @param clientId the user name or client id.
     * @param secret   the password or client secret.
     * @param tokenUrl the token address, for {@code oidc}.
     * @param audience the audience, for {@code oidc}.
     * @param scope    the scope, for {@code oidc}.
     */
    public record Auth(@DefaultValue("none") CamundaAuth method, String clientId, String secret, String tokenUrl, String audience, String scope) {

        @Override
        public String toString() {
            return MessageFormat.format("Auth[method={0}, clientId={1}]", method, clientId);
        }
    }
}
