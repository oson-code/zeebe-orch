package uz.osoncode.zeebeorch.orchestrator.integration.camunda.mapper;

import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.config.CamundaProperties;
import uz.osoncode.zeebeorch.zeebe.connection.CamundaEnvironment;

/** Turns configuration into connection settings. */
@Component
public class CamundaSettingsMapper {

    public CamundaEnvironment toEnvironment(String id, CamundaProperties.Environment settings, CamundaProperties.Auth auth) {
        return new CamundaEnvironment(id, settings.grpcAddress(), settings.restAddress(), settings.preferRest(), settings.leases(), settings.physicalTenantId(),
                new CamundaEnvironment.Credentials(auth.method(), auth.clientId(), auth.secret(), auth.tokenUrl(), auth.audience(), auth.scope()), settings.requestTimeout());
    }
}
