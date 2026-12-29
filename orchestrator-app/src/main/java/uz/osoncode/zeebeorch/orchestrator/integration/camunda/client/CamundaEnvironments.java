package uz.osoncode.zeebeorch.orchestrator.integration.camunda.client;

import java.text.MessageFormat;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.config.CamundaProperties;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.mapper.CamundaSettingsMapper;
import uz.osoncode.zeebeorch.zeebe.connection.CamundaConnection;
import uz.osoncode.zeebeorch.zeebe.job.ZeebeJobs;

/** The job connections to every Camunda environment. */
@Component
public class CamundaEnvironments implements DisposableBean {

    private final Map<String, CamundaConnection> connections = new TreeMap<>();

    public CamundaEnvironments(CamundaProperties properties, CamundaSettingsMapper mapper) {
        properties.environments().forEach((id, settings) -> connections.put(id, new CamundaConnection(mapper.toEnvironment(id, settings, settings.auth()))));
    }

    public Set<String> names() {
        return new TreeSet<>(connections.keySet());
    }

    /** @throws OrchestratorException when there is no such environment. */
    public ZeebeJobs jobs(String environment) {
        CamundaConnection connection = connections.get(environment);
        if (connection == null) {
            throw OrchestratorException.notFound(MessageFormat.format("environment {0}", environment));
        }
        return connection.jobs();
    }

    @Override
    public void destroy() {
        connections.values().forEach(CamundaConnection::close);
    }
}
