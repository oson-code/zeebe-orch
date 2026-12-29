package uz.osoncode.zeebeorch.orchestrator.feature.route.api;

import java.time.Instant;
import java.util.UUID;

/**
 * A canary to watch.
 *
 * @param routeId   the route.
 * @param pool      the canary.
 * @param since     when the route was last changed. Older runs don't count against the canary.
 * @param guardrail its limits.
 */
public record CanaryWatch(UUID routeId, PoolState pool, Instant since, Guardrail guardrail) {
}
