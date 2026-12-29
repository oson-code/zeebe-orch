package uz.osoncode.zeebeorch.transport.adapter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import uz.osoncode.zeebeorch.transport.exception.TransportException;

/** The running subscriptions of one consumer. Closing them all is how a consumer makes sure that nothing goes on reading. */
public final class OpenSubscriptions implements AutoCloseable {

    private final Set<Subscription> open = new HashSet<>();
    private boolean closed;

    /**
     * Remembers a subscription until it is closed.
     *
     * @param subscription has just been started.
     * @return the subscription to hand out.
     * @throws TransportException when the consumer was closed in the meantime.
     */
    public Subscription add(Subscription subscription) {
        if (remember(subscription)) {
            return () -> close(subscription);
        }
        subscription.close();
        throw new TransportException("the consumer is closed");
    }

    private synchronized boolean remember(Subscription subscription) {
        return !closed && open.add(subscription);
    }

    private void close(Subscription subscription) {
        subscription.close();
        forget(subscription);
    }

    private synchronized void forget(Subscription subscription) {
        open.remove(subscription);
    }

    private synchronized List<Subscription> closeForNewOnes() {
        closed = true;
        return new ArrayList<>(open);
    }

    /** Ends every subscription and waits for its running handlers. */
    @Override
    public void close() {
        closeForNewOnes().forEach(this::close);
    }
}
