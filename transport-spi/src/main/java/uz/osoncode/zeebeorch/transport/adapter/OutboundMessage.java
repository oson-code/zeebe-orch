package uz.osoncode.zeebeorch.transport.adapter;

import java.util.Map;

/**
 * A message ready for a broker.
 *
 * @param id       the dispatch id. Publishing twice gives two messages with the same id.
 * @param body     the encoded envelope.
 * @param headers  native broker headers.
 * @param priority Zeebe job priority, for brokers that support one.
 */
public record OutboundMessage(String id, byte[] body, Map<String, String> headers, int priority) {

    public OutboundMessage {
        headers = Map.copyOf(headers);
    }
}
