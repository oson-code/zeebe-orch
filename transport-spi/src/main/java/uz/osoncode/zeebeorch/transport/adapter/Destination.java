package uz.osoncode.zeebeorch.transport.adapter;

/**
 * Where messages of one pool go.
 *
 * @param name          the topic, stream or queue.
 * @param consumerGroup the consumer group sharing it. Queue brokers ignore it.
 */
public record Destination(String name, String consumerGroup) {

    public Destination {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("destination name is required");
        }
    }
}
