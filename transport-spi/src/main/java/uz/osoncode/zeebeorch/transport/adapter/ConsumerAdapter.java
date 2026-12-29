package uz.osoncode.zeebeorch.transport.adapter;

import uz.osoncode.zeebeorch.transport.exception.TransportException;

/** Receives job envelopes from one broker, for the Java client and the managed runtimes. */
public interface ConsumerAdapter extends AutoCloseable {

    /** @return the transport key, such as {@code kafka}. */
    String transport();

    /**
     * Starts receiving.
     *
     * @param destination the destination and consumer group.
     * @param consumerId  unique per running process.
     * @param concurrency how many messages may be handled at once.
     * @param handler     called for each message.
     * @return the running subscription.
     * @throws TransportException when the broker refuses or cannot be reached.
     */
    Subscription subscribe(Destination destination, String consumerId, int concurrency, MessageHandler handler);

    /** Closes every subscription that is still open, and the connection. */
    @Override
    void close();
}
