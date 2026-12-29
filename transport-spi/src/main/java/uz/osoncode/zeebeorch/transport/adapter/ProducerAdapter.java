package uz.osoncode.zeebeorch.transport.adapter;

import java.util.concurrent.CompletionStage;
import uz.osoncode.zeebeorch.transport.exception.TransportException;

/**
 * Sends job envelopes to one broker. Implementations are thread-safe, and are found through
 * {@link TransportFactory} and {@link java.util.ServiceLoader}.
 *
 * <p>Delivery is at least once: after a failed or unanswered publish the caller publishes the same message again.
 */
public interface ProducerAdapter extends AutoCloseable {

    /** @return the transport key, such as {@code kafka}. */
    String transport();

    /**
     * Creates the destination and its consumer group when missing. Does nothing when they exist.
     *
     * @throws TransportException when the broker refuses or cannot be reached.
     */
    void ensureDestination(Destination destination);

    /**
     * Publishes one message.
     *
     * @return completes only after the broker confirmed that it stored the message, and completes with a
     *         {@link TransportException} otherwise.
     */
    CompletionStage<PublishReceipt> publish(Destination destination, OutboundMessage message);

    /** @return how many messages wait for a consumer, or {@link BrokerLag#UNKNOWN}. Never throws. */
    BrokerLag lag(Destination destination);

    /** @return whether the broker answers. Never throws. */
    boolean healthy();

    @Override
    void close();
}
