package uz.osoncode.zeebeorch.transport.adapter;

/** Handles one message. */
@FunctionalInterface
public interface MessageHandler {

    /**
     * Handles a message and returns when all its work is done. The caller runs no more handlers at once than the
     * subscription's concurrency, so a busy worker takes no new messages.
     *
     * @param message the message.
     * @param confirm tells the broker to forget the message. Call it once the job is claimed or refused: from then on
     *                the lease protects the job, not the broker. Without this call the message is delivered again.
     * @throws Exception to have an unconfirmed message delivered again.
     */
    void handle(InboundMessage message, Runnable confirm) throws Exception;
}
