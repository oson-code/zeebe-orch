package uz.osoncode.zeebeorch.ledger.model;

import java.util.List;
import java.util.UUID;

/**
 * The routing decision the ledger is asked to carry out.
 *
 * @param routeId      the route.
 * @param routeVersion the version the decision was made on. A newer version voids the decision.
 * @param poolId       the chosen pool.
 * @param transport    its broker.
 * @param destination  its topic, stream or queue.
 * @param shadows      pools that get a copy.
 * @param policy       the limits.
 * @param traceparent  trace context, or null.
 * @param tracestate   trace state, or null.
 */
public record DispatchPlan(UUID routeId, long routeVersion, UUID poolId, String transport, String destination, List<ShadowTarget> shadows,
                           LeasePolicy policy, String traceparent, String tracestate) {
}
