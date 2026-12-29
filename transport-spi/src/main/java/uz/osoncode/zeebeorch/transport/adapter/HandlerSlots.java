package uz.osoncode.zeebeorch.transport.adapter;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Runs handlers on virtual threads, never more at once than allowed. Shared by the consumer adapters. */
public final class HandlerSlots implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(HandlerSlots.class);

    private final MessageHandler handler;
    private final Semaphore slots;
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();

    public HandlerSlots(MessageHandler handler, int concurrency) {
        this.handler = handler;
        this.slots = new Semaphore(concurrency);
    }

    /** @return whether a slot was taken in time. Follow with {@link #run} or {@link #release}. */
    public boolean acquire(long timeoutMillis) throws InterruptedException {
        return slots.tryAcquire(timeoutMillis, TimeUnit.MILLISECONDS);
    }

    /** Gives back a slot that was taken but not used. */
    public void release() {
        slots.release();
    }

    /** @return the number of free slots. */
    public int free() {
        return slots.availablePermits();
    }

    /**
     * Runs the handler in a slot already taken, and frees the slot afterwards.
     *
     * @param message   the message.
     * @param confirm   confirms it to the broker; called at most once.
     * @param redeliver called when the handler ends without confirming.
     */
    public void run(InboundMessage message, Runnable confirm, Runnable redeliver) {
        threads.execute(() -> {
            AtomicBoolean confirmed = new AtomicBoolean();
            try {
                handler.handle(message, () -> {
                    if (!confirmed.get()) {
                        confirm.run();
                        confirmed.set(true);
                    }
                });
            } catch (Exception e) {
                // no stack trace: a worker that cannot reach the orchestrator would fill the log
                log.warn("handling a message failed, confirmed={}: {}", confirmed.get(), e.toString());
            } finally {
                slots.release();
                if (!confirmed.get()) {
                    redeliver.run();
                }
            }
        });
    }

    /** Waits for running handlers. */
    @Override
    public void close() {
        threads.close();
    }
}
