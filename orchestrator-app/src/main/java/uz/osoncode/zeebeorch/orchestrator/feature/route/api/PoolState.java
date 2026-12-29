package uz.osoncode.zeebeorch.orchestrator.feature.route.api;

import java.util.List;
import java.util.UUID;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.routing.enums.PoolKind;
import uz.osoncode.zeebeorch.routing.model.RouteKey;

/**
 * A pool as it is now.
 *
 * @param id               the pool.
 * @param key              the job type it serves.
 * @param kind             who runs its workers.
 * @param managedVersionId the managed version, or null.
 * @param versionNumber    the number of that version, or null.
 * @param transport        the broker.
 * @param destination      the topic, stream or queue.
 * @param consumerGroup    the consumer group.
 * @param desiredState     what it should do.
 * @param workers          workers that can take new jobs.
 */
public record PoolState(UUID id, RouteKey key, PoolKind kind, UUID managedVersionId, Integer versionNumber, String transport, String destination, String consumerGroup, DesiredState desiredState, List<String> workers) {

    /** @return whether new jobs may go there. */
    public boolean available() {
        return desiredState == DesiredState.RUNNING && !workers.isEmpty();
    }
}
