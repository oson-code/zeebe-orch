package uz.osoncode.zeebeorch.ledger.store;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;
import uz.osoncode.zeebeorch.ledger.enums.EffectResult;
import uz.osoncode.zeebeorch.ledger.model.Effect;
import uz.osoncode.zeebeorch.ledger.model.LeaseRef;

/** Steps that must run once per job, across all its runs. */
public final class EffectStore {

    private final JdbcClient jdbc;
    private final TransactionOperations transactions;
    private final RecoveryStore recovery;

    public EffectStore(JdbcClient jdbc, TransactionOperations transactions, RecoveryStore recovery) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.recovery = recovery;
    }

    private record Step(String state, String result, String beginToken) {
    }

    /**
     * Asks whether to do a step. When an earlier run left it unfinished, the job is held.
     *
     * @param beginToken chosen by the caller and repeated when it retries a call that got no answer.
     */
    public Effect begin(LeaseRef lease, String name, String beginToken) {
        return transactions.execute(tx -> {
            JobLocks.lockJobs(jdbc, List.of(lease.dispatchId()));
            if (!LeaseCheck.passes(jdbc, lease)) {
                return new Effect(EffectResult.STALE, null);
            }
            int started = jdbc.sql("""
                    INSERT INTO effect_journal (environment, job_key, name, state, begin_token, dispatch_id)
                    SELECT environment, job_key, ?, 'STARTED', ?, id FROM dispatch WHERE id = ? ON CONFLICT DO NOTHING""").params(name, beginToken, lease.dispatchId()).update();
            if (started == 1) {
                return new Effect(EffectResult.PROCEED, null);
            }
            Step step = find(lease.dispatchId(), name).orElseThrow();
            if (step.state().equals("DONE")) {
                return new Effect(EffectResult.ALREADY_DONE, step.result());
            }
            if (step.beginToken().equals(beginToken)) {
                return new Effect(EffectResult.PROCEED, null);
            }
            recovery.hold(lease.dispatchId(), java.text.MessageFormat.format("step {0} was started before and its outcome is unknown", name));
            return new Effect(EffectResult.IN_DOUBT, null);
        });
    }

    /**
     * Stores the result of a step.
     *
     * @return false when the caller does not hold the lease. The step then stays in doubt, which is the truth.
     */
    public boolean finish(LeaseRef lease, String name, String resultJson) {
        return transactions.execute(tx -> LeaseCheck.passes(jdbc, lease) && jdbc.sql("""
                UPDATE effect_journal e SET state = 'DONE', result = ?::jsonb, done_at = now() FROM dispatch d
                WHERE d.id = ? AND e.environment = d.environment AND e.job_key = d.job_key AND e.name = ? AND e.dispatch_id = d.id""").params(resultJson, lease.dispatchId(), name).update() == 1);
    }

    /** Declares that a started step certainly did not happen, so a later run may try it. */
    public boolean release(LeaseRef lease, String name) {
        return transactions.execute(tx -> LeaseCheck.passes(jdbc, lease) && jdbc.sql("""
                DELETE FROM effect_journal e USING dispatch d
                WHERE d.id = ? AND e.environment = d.environment AND e.job_key = d.job_key AND e.name = ? AND e.state = 'STARTED' AND e.dispatch_id = d.id""").params(lease.dispatchId(), name).update() == 1);
    }

    private Optional<Step> find(UUID dispatchId, String name) {
        return jdbc.sql("""
                SELECT e.state, e.result, e.begin_token FROM effect_journal e JOIN dispatch d ON e.environment = d.environment AND e.job_key = d.job_key
                WHERE d.id = ? AND e.name = ?""").params(dispatchId, name).query((row, n) -> new Step(row.getString(1), row.getString(2), row.getString(3))).optional();
    }
}
