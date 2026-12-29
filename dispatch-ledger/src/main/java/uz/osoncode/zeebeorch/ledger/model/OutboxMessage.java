package uz.osoncode.zeebeorch.ledger.model;

import java.util.UUID;

/**
 * A message to publish.
 *
 * @param id           the outbox row.
 * @param dispatchId   the run, or null for a shadow copy.
 * @param transport    the broker.
 * @param destination  the topic, stream or queue.
 * @param envelopeJson the envelope.
 * @param attempts     publish attempts so far.
 */
public record OutboxMessage(UUID id, UUID dispatchId, String transport, String destination, String envelopeJson, int attempts) {
}
