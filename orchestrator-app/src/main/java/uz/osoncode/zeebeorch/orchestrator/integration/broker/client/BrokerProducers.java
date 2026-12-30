package uz.osoncode.zeebeorch.orchestrator.integration.broker.client;

import java.text.MessageFormat;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import lombok.Getter;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.integration.broker.config.BrokerProperties;
import uz.osoncode.zeebeorch.transport.adapter.Destination;
import uz.osoncode.zeebeorch.transport.adapter.ProducerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.TransportRegistry;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;

/** One producer per configured broker. */
@Component
public class BrokerProducers implements DisposableBean {

    private final Map<String, ProducerAdapter> producers = new TreeMap<>();
    @Getter
    private final String defaultTransport;

    public BrokerProducers(BrokerProperties properties) {
        defaultTransport = properties.defaultTransport();
        TransportRegistry registry = TransportRegistry.discover();
        properties.transports().forEach((transport, broker) -> producers.put(transport, registry.get(transport).createProducer(new TransportSettings(broker.uri(), broker.options()))));
    }

    public Set<String> transports() {
        return Set.copyOf(producers.keySet());
    }

    /** @throws OrchestratorException when the broker is not configured. */
    public ProducerAdapter get(String transport) {
        requireConfigured(transport);
        return producers.get(transport);
    }

    /** @throws OrchestratorException when the broker is not configured. */
    public void requireConfigured(String transport) {
        if (!producers.containsKey(transport)) {
            throw OrchestratorException.invalid(MessageFormat.format("transport {0} is not configured, available: {1}", transport, producers.keySet()));
        }
    }

    /** @return how many messages wait there. Empty when the broker cannot say or was taken out of the settings: one old pool must not stop the background tasks. */
    public OptionalLong waiting(String transport, Destination destination) {
        ProducerAdapter producer = producers.get(transport);
        return producer == null ? OptionalLong.empty() : producer.lag(destination).waiting();
    }

    @Override
    public void destroy() {
        producers.values().forEach(ProducerAdapter::close);
    }
}
