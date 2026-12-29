package uz.osoncode.zeebeorch.routing.conflict;

/**
 * Where workers consume. Workers on the same channel share its messages.
 *
 * @param transport     the broker.
 * @param destination   the topic, stream or queue.
 * @param consumerGroup the consumer group.
 */
public record Channel(String transport, String destination, String consumerGroup) {
}
