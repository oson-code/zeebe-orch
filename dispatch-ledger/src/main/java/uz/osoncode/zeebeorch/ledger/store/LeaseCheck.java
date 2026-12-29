package uz.osoncode.zeebeorch.ledger.store;

import org.springframework.jdbc.core.simple.JdbcClient;
import uz.osoncode.zeebeorch.ledger.model.LeaseRef;

/** Whether a caller still holds a job. */
final class LeaseCheck {

    private LeaseCheck() {
    }

    /** Locks the run, so it cannot be evicted between this check and the change that follows. Needs a transaction. */
    static boolean passes(JdbcClient jdbc, LeaseRef lease) {
        return jdbc.sql("""
                SELECT 1 FROM dispatch WHERE id = ? AND lease_token_hash = ? AND fencing_epoch = ? AND holder_worker_id = ? AND holder_claim_id = ? AND state IN ('CLAIMED', 'SUSPECT') FOR UPDATE""")
                .params(lease.dispatchId(), LeaseTokens.hash(lease.leaseToken()), lease.fencingEpoch(), lease.workerId(), lease.claimId()).query(Integer.class).optional().isPresent();
    }
}
