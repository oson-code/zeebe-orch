package uz.osoncode.zeebeorch.transport.adapter;

/**
 * Creates the adapters of one broker. This is the extension point for custom brokers: implement it, name the class in
 * {@code META-INF/services/uz.osoncode.zeebeorch.transport.adapter.TransportFactory} and put the jar on the class path.
 */
public interface TransportFactory {

    /** @return the transport key used in configuration and pools, in lower case. */
    String transport();

    ProducerAdapter createProducer(TransportSettings settings);

    ConsumerAdapter createConsumer(TransportSettings settings);
}
