package uz.osoncode.zeebeorch.ledger.model;

import java.util.UUID;

/**
 * A pool that gets a copy.
 *
 * @param poolId      the pool.
 * @param transport   its broker.
 * @param destination its topic, stream or queue.
 */
public record ShadowTarget(UUID poolId, String transport, String destination) {
}
