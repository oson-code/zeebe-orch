package uz.osoncode.zeebeorch.transport.rabbitmq;

import uz.osoncode.zeebeorch.transport.adapter.ConsumerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.ProducerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.TransportFactory;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;

/** Provides the {@value #TRANSPORT} transport. */
public final class RabbitMqTransportFactory implements TransportFactory {

    static final String TRANSPORT = "rabbitmq";

    @Override
    public String transport() {
        return TRANSPORT;
    }

    @Override
    public ProducerAdapter createProducer(TransportSettings settings) {
        return new RabbitMqProducer(settings);
    }

    @Override
    public ConsumerAdapter createConsumer(TransportSettings settings) {
        return new RabbitMqConsumer(settings);
    }
}
