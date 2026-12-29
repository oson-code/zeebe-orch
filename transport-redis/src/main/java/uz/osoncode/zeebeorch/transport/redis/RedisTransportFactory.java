package uz.osoncode.zeebeorch.transport.redis;

import uz.osoncode.zeebeorch.transport.adapter.ConsumerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.ProducerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.TransportFactory;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;

/** Provides the {@value #TRANSPORT} transport. */
public final class RedisTransportFactory implements TransportFactory {

    static final String TRANSPORT = "redis";

    @Override
    public String transport() {
        return TRANSPORT;
    }

    @Override
    public ProducerAdapter createProducer(TransportSettings settings) {
        return new RedisProducer(settings);
    }

    @Override
    public ConsumerAdapter createConsumer(TransportSettings settings) {
        return new RedisConsumer(settings);
    }
}
