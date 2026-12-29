package uz.osoncode.zeebeorch.transport.adapter;

import java.util.Map;

/**
 * A message taken from a broker.
 *
 * @param body    the encoded envelope.
 * @param headers native broker headers.
 */
public record InboundMessage(byte[] body, Map<String, String> headers) {

    public InboundMessage {
        headers = Map.copyOf(headers);
    }
}
