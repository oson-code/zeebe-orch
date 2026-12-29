package uz.osoncode.zeebeorch.routing.conflict;

import uz.osoncode.zeebeorch.routing.enums.PoolKind;
import uz.osoncode.zeebeorch.routing.enums.WorkerState;
import uz.osoncode.zeebeorch.routing.model.RouteKey;

/**
 * An existing worker serving a job type.
 *
 * @param workerId   the worker.
 * @param owner      the principal that registered it.
 * @param ownerEpoch the current ownership number.
 * @param kind       who runs it.
 * @param key        the job type it serves.
 * @param matcherKey the header matchers of the route it is on; empty for the general route.
 * @param channel    where it consumes.
 * @param versionId  the managed version, or null.
 * @param state      its state.
 */
public record Binding(String workerId, String owner, long ownerEpoch, PoolKind kind, RouteKey key, String matcherKey, Channel channel,
                      String versionId, WorkerState state) {
}
