package uz.osoncode.zeebeorch.routing.conflict;

import uz.osoncode.zeebeorch.routing.enums.PoolKind;
import uz.osoncode.zeebeorch.routing.model.RouteKey;

/**
 * A worker that wants to serve a job type.
 *
 * @param workerId            the worker.
 * @param owner               the calling principal.
 * @param presentedOwnerEpoch the ownership number the caller knows, or null.
 * @param kind                who runs it.
 * @param key                 the job type.
 * @param matcherKey          the header matchers of the wanted route; empty for the general route.
 * @param channel             where it consumes.
 * @param versionId           the managed version, or null.
 * @param canary              whether it asks to run as a canary beside what exists.
 * @param granted             whether the caller has a grant for the job type.
 * @param capable             whether the worker supports what the job type needs.
 */
public record BindingRequest(String workerId, String owner, Long presentedOwnerEpoch, PoolKind kind, RouteKey key, String matcherKey,
                             Channel channel, String versionId, boolean canary, boolean granted, boolean capable) {
}
