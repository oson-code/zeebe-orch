package uz.osoncode.zeebeorch.orchestrator.feature.system.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import uz.osoncode.zeebeorch.orchestrator.feature.system.config.LinkProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.system.dto.SystemView;
import uz.osoncode.zeebeorch.orchestrator.integration.broker.client.BrokerProducers;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.config.CamundaProperties;

@Service
@RequiredArgsConstructor
public class SystemService {

    private final CamundaProperties environments;
    private final BrokerProducers brokers;
    private final LinkProperties links;

    /** Every signed-in person may see this: it holds names only. */
    public SystemView describe() {
        return new SystemView(environments.environments().entrySet().stream().map(entry -> new SystemView.EnvironmentView(entry.getKey(), entry.getValue().operateUrl())).toList(),
                brokers.transports().stream().sorted().map(name -> new SystemView.TransportView(name, brokers.get(name).healthy(), name.equals(brokers.getDefaultTransport()))).toList(),
                links.traceUrl(), links.logsUrl());
    }
}
