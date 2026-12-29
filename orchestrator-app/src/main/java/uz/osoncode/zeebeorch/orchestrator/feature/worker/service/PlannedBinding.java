package uz.osoncode.zeebeorch.orchestrator.feature.worker.service;

import java.util.Map;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolRequest;

/**
 * A pool that a worker is about to join.
 *
 * @param pool           the pool.
 * @param headerMatchers the headers that select its route; empty for the general route.
 * @param matcherKey     the same in canonical form.
 * @param granted        whether the caller may serve the job type.
 */
public record PlannedBinding(PoolRequest pool, Map<String, String> headerMatchers, String matcherKey, boolean granted) {
}
