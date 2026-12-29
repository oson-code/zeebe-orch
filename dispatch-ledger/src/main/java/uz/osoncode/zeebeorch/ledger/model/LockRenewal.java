package uz.osoncode.zeebeorch.ledger.model;

import java.time.Duration;
import java.util.UUID;

/**
 * A Zeebe lock that needs extending.
 *
 * @param dispatchId       the run.
 * @param job              the job.
 * @param nativeLeaseToken Zeebe's lease that this run knows, or null without leases. Zeebe refuses it when it has offered the job again since.
 * @param zeebeTimeout     the new lock length, counted from now.
 */
public record LockRenewal(UUID dispatchId, JobRef job, String nativeLeaseToken, Duration zeebeTimeout) {
}
