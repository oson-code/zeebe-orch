package uz.osoncode.zeebeorch.transport.adapter;

import java.text.MessageFormat;
import java.util.Collection;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.TreeMap;
import uz.osoncode.zeebeorch.transport.exception.TransportException;

/** Finds the factory for a transport key. */
public final class TransportRegistry {

    private final Map<String, TransportFactory> factories = new TreeMap<>();

    /**
     * @throws IllegalStateException when two factories claim the same key.
     */
    public TransportRegistry(Collection<? extends TransportFactory> available) {
        for (TransportFactory factory : available) {
            TransportFactory other = factories.putIfAbsent(factory.transport(), factory);
            if (other != null) {
                throw new IllegalStateException(MessageFormat.format("transport {0} is provided by both {1} and {2}",
                        factory.transport(), other.getClass().getName(), factory.getClass().getName()));
            }
        }
    }

    /** @return a registry of every factory on the class path. */
    public static TransportRegistry discover() {
        return new TransportRegistry(ServiceLoader.load(TransportFactory.class).stream().map(ServiceLoader.Provider::get).toList());
    }

    /**
     * @throws TransportException when no such transport is on the class path.
     */
    public TransportFactory get(String transport) {
        TransportFactory factory = factories.get(transport);
        if (factory == null) {
            throw new TransportException(MessageFormat.format("unknown transport {0}, available: {1}", transport, factories.keySet()));
        }
        return factory;
    }
}
