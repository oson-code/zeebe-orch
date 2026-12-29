package uz.osoncode.zeebeorch.ledger.store;

import java.util.Collection;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The one order in which rows are locked: {@code job_fence}, then {@code dispatch}, then everything that belongs to a run
 * (commands, messages, steps). Transactions that keep to it can wait for each other, but never in a circle.
 */
final class JobLocks {

    private JobLocks() {
    }

    /** Locks the jobs of these runs. Offers of the same jobs wait until the transaction ends. */
    static void lockJobs(JdbcClient jdbc, Collection<UUID> dispatchIds) {
        if (!dispatchIds.isEmpty()) {
            jdbc.sql("""
                    SELECT 1 FROM job_fence WHERE (environment, job_key) IN (SELECT environment, job_key FROM dispatch WHERE id IN (:ids))
                    ORDER BY environment, job_key FOR UPDATE""").param("ids", dispatchIds).query(Integer.class).list();
        }
    }

    /**
     * Locks the job of a run if it has waited for a worker in vain before.
     *
     * @return whether it has.
     */
    static boolean lockJobThatWaited(JdbcClient jdbc, UUID dispatchId) {
        return jdbc.sql("""
                SELECT 1 FROM job_fence f JOIN dispatch d ON f.environment = d.environment AND f.job_key = d.job_key
                WHERE d.id = ? AND f.unclaimed_attempts > 0 FOR UPDATE OF f""").param(dispatchId).query(Integer.class).optional().isPresent();
    }

    /** Locks a run whose job stays as it is. */
    static void lockRun(JdbcClient jdbc, UUID dispatchId) {
        jdbc.sql("SELECT 1 FROM dispatch WHERE id = ? FOR UPDATE").param(dispatchId).query(Integer.class).optional();
    }
}
