package uz.osoncode.zeebeorch.transport.adapter;

/** A running subscription. */
public interface Subscription extends AutoCloseable {

    /** Stops receiving and waits for running handlers to return. Messages not yet handled go to other consumers. */
    @Override
    void close();
}
