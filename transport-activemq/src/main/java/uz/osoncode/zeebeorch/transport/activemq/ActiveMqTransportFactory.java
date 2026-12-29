package uz.osoncode.zeebeorch.transport.activemq;

import uz.osoncode.zeebeorch.transport.adapter.ConsumerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.ProducerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.TransportFactory;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;

/** Provides the {@value #TRANSPORT} transport. */
public final class ActiveMqTransportFactory implements TransportFactory {

    static final String TRANSPORT = "activemq";

    @Override
    public String transport() {
        return TRANSPORT;
    }

    @Override
    public ProducerAdapter createProducer(TransportSettings settings) {
        return new ActiveMqProducer(settings);
    }

    @Override
    public ConsumerAdapter createConsumer(TransportSettings settings) {
        return new ActiveMqConsumer(settings);
    }
}
