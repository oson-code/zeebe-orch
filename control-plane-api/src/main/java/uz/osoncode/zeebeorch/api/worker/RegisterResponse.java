package uz.osoncode.zeebeorch.api.worker;

import java.util.List;
import java.util.UUID;

/**
 * The worker is registered.
 *
 * @param workerId                 the worker.
 * @param ownerEpoch               its ownership number. Send it with heartbeats.
 * @param heartbeatIntervalSeconds how often to send a worker heartbeat.
 * @param subscriptions            what to consume.
 */
public record RegisterResponse(String workerId, long ownerEpoch, int heartbeatIntervalSeconds, List<Subscription> subscriptions) {

    /**
     * A channel to consume.
     *
     * @param jobType       the job type.
     * @param poolId        the pool joined.
     * @param transport     the broker.
     * @param destination   topic, stream or queue.
     * @param consumerGroup consumer group.
     * @param decision      ACCEPT, MERGE_POOL or SPLIT_BY_WEIGHT.
     */
    public record Subscription(String jobType, UUID poolId, String transport, String destination, String consumerGroup, String decision) {
    }
}
