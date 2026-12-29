package uz.osoncode.zeebeorch.ledger.model;

import java.time.Instant;
import uz.osoncode.zeebeorch.ledger.enums.ClaimResult;

/**
 * The answer to a claim or heartbeat.
 *
 * @param result          the outcome.
 * @param leaseExpiresAt  when the lease ends without another heartbeat, or null.
 * @param cancelRequested whether the process was cancelled and the worker should stop.
 */
public record Claim(ClaimResult result, Instant leaseExpiresAt, boolean cancelRequested) {
}
