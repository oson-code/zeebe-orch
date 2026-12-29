package uz.osoncode.zeebeorch.transport.adapter;

/**
 * Proof that the broker stored a message.
 *
 * @param brokerMessageId the broker's own id or offset, for troubleshooting.
 */
public record PublishReceipt(String brokerMessageId) {
}
