package uz.osoncode.zeebeorch.transport.envelope;

import java.time.Instant;

/**
 * The time limits a worker has to respect.
 *
 * @param claimBy          the moment after which a claim is refused and the job is sent again.
 * @param ttlSeconds       how long a lease lasts without a heartbeat.
 * @param heartbeatSeconds how often to send a heartbeat.
 */
public record LeaseTerms(Instant claimBy, int ttlSeconds, int heartbeatSeconds) {
}
