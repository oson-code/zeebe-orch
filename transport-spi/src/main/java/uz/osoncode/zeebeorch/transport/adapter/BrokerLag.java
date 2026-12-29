package uz.osoncode.zeebeorch.transport.adapter;

import java.util.OptionalLong;

/**
 * Messages waiting for a consumer.
 *
 * @param waiting the count, or empty when the broker cannot tell. The ledger's own count is used then.
 */
public record BrokerLag(OptionalLong waiting) {

    /** The broker cannot tell. */
    public static final BrokerLag UNKNOWN = new BrokerLag(OptionalLong.empty());

    public static BrokerLag of(long waiting) {
        return new BrokerLag(OptionalLong.of(waiting));
    }
}
