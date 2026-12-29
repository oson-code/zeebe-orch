package uz.osoncode.zeebeorch.transport.kafka;

import uz.osoncode.zeebeorch.transport.adapter.ConsumerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.ProducerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.TransportFactory;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;

/** Provides the {@value #TRANSPORT} transport. */
public final class KafkaTransportFactory implements TransportFactory {

    static final String TRANSPORT = "kafka";

    @Override
    public String transport() {
        return TRANSPORT;
    }

    @Override
    public ProducerAdapter createProducer(TransportSettings settings) {
        return new KafkaProducer(settings);
    }

    @Override
    public ConsumerAdapter createConsumer(TransportSettings settings) {
        return new KafkaConsumer(settings);
    }
}
