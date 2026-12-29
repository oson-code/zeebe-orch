package uz.osoncode.zeebeorch.ledger.model;

import java.time.Duration;
import uz.osoncode.zeebeorch.ledger.enums.RerunPolicy;

/**
 * The limits of a run, copied from its route when it starts.
 *
 * @param leaseTtl       how long a claim lasts without a heartbeat.
 * @param reconnectGrace how long a silent worker may take to come back.
 * @param claimTimeout   how long a message may wait for a worker.
 * @param zeebeTimeout   the lock asked of Zeebe. It is extended long before it ends.
 * @param maxUnclaimed   runs in a row nobody claimed before the job is quarantined.
 * @param rerunPolicy    what happens when a worker is lost.
 */
public record LeasePolicy(Duration leaseTtl, Duration reconnectGrace, Duration claimTimeout, Duration zeebeTimeout, int maxUnclaimed,
                          RerunPolicy rerunPolicy) {
}
