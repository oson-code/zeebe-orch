package uz.osoncode.zeebeorch.routing.model;

import java.time.Instant;
import java.util.UUID;

/**
 * A temporary pin to one pool.
 *
 * @param id                 the override.
 * @param key                the route key it applies to.
 * @param processInstanceKey the pinned process instance, or null for the whole job type.
 * @param poolId             the pool.
 * @param strict             whether to wait for the pool rather than route normally when it is unavailable.
 * @param expiresAt          when the pin ends.
 */
public record RouteOverride(UUID id, RouteKey key, Long processInstanceKey, UUID poolId, boolean strict, Instant expiresAt) {

    /** @return whether the pin is live and applies to the job. */
    public boolean appliesTo(JobFacts job, Instant now) {
        return now.isBefore(expiresAt) && key.equals(job.key())
                && (processInstanceKey == null || processInstanceKey == job.processInstanceKey());
    }
}
