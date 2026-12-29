package uz.osoncode.zeebeorch.ledger.store;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;
import uz.osoncode.zeebeorch.ledger.enums.SettleKind;
import uz.osoncode.zeebeorch.ledger.enums.SettleOutcome;
import uz.osoncode.zeebeorch.ledger.model.JobRef;
import uz.osoncode.zeebeorch.ledger.model.JobTypeRef;
import uz.osoncode.zeebeorch.ledger.model.SettleTask;

/** Commands owed to Zeebe. */
public final class SettleStore {

    private final JdbcClient jdbc;
    private final TransactionOperations transactions;

    public SettleStore(JdbcClient jdbc, TransactionOperations transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    /**
     * Takes commands that are due and hides them from other replicas for a while.
     *
     * @param without environments to leave out.
     */
    public List<SettleTask> take(int limit, Duration hideFor, Set<String> without) {
        return jdbc.sql("""
                WITH taken AS (
                    UPDATE settle_command SET state = 'SENDING', attempts = attempts + 1, next_attempt_at = now() + make_interval(secs => ?)
                    WHERE id IN (SELECT c.id FROM settle_command c WHERE c.state IN ('PENDING', 'SENDING', 'OFFERED_AGAIN') AND c.next_attempt_at <= now()
                                   AND EXISTS (SELECT 1 FROM dispatch d WHERE d.id = c.dispatch_id AND d.environment <> ALL (?))
                                 ORDER BY c.next_attempt_at LIMIT ? FOR UPDATE SKIP LOCKED)
                    RETURNING id, dispatch_id, kind, payload, attempts)
                SELECT t.*, d.environment, d.job_key, d.tenant_id, d.job_type, extract(epoch FROM now() - d.created_at) AS age_seconds, d.native_lease_token, d.retries, d.traceparent FROM taken t JOIN dispatch d ON d.id = t.dispatch_id""")
                .params(hideFor.toMillis() / 1000.0, without.toArray(String[]::new), limit)
                .query((row, n) -> new SettleTask(row.getObject("id", UUID.class), row.getObject("dispatch_id", UUID.class),
                        new JobRef(row.getString("environment"), row.getLong("job_key")), row.getString("tenant_id"), row.getString("job_type"),
                        Duration.ofMillis((long) (row.getDouble("age_seconds") * 1000)), SettleKind.valueOf(row.getString("kind")),
                        JsonText.read(row.getString("payload")), row.getString("native_lease_token"), row.getInt("retries"), row.getInt("attempts"),
                        row.getString("traceparent"))).list();
    }

    /** @return job types with a command that can only be sent after Zeebe offers its job again. */
    public List<JobTypeRef> typesWaitingForAnOffer() {
        return jdbc.sql("SELECT DISTINCT d.environment, d.tenant_id, d.job_type FROM settle_command c JOIN dispatch d ON d.id = c.dispatch_id WHERE c.state = 'WAITING_ACTIVATION'")
                .query((row, n) -> new JobTypeRef(row.getString(1), row.getString(2), row.getString(3))).list();
    }

    /**
     * Records how Zeebe reacted.
     *
     * @param retryIn when to try again if Zeebe was unavailable.
     */
    public void finish(SettleTask task, SettleOutcome outcome, String error, Duration retryIn) {
        transactions.executeWithoutResult(tx -> {
            JobLocks.lockRun(jdbc, task.dispatchId());
            if (ended(task)) {
                return;
            }
            switch (outcome) {
                case ACCEPTED -> accepted(task);
                case JOB_GONE -> jobGone(task);
                case NOT_ACTIVATED -> notActivated(task, error);
                case REJECTED -> rejected(task, error);
                case UNAVAILABLE -> retry(task, error, retryIn);
            }
        });
    }

    /** A newer run or a person's decision ended this command while it was on its way, and took into account that it may have worked. */
    private boolean ended(SettleTask task) {
        return jdbc.sql("SELECT state = 'DONE' FROM settle_command WHERE id = ?").param(task.id()).query(Boolean.class).single();
    }

    private void accepted(SettleTask task) {
        boolean offeredAgain = offeredAgain(task);
        done(task);
        if (task.kind().carriesAnswer()) {
            closeAnswered(task);
        }
        if (task.kind() == SettleKind.FAIL && offeredAgain) {
            // the new offer came before this run was closed, so no run was started for it
            addCommand(task, SettleKind.HAND_BACK);
        }
        if (task.kind() == SettleKind.RAISE_INCIDENT && !offeredAgain) {
            jdbc.sql("UPDATE dispatch SET incident_raised = true, updated_at = now() WHERE id = ?").param(task.dispatchId()).update();
        }
    }

    private boolean offeredAgain(SettleTask task) {
        return jdbc.sql("SELECT state = 'OFFERED_AGAIN' FROM settle_command WHERE id = ?").param(task.id()).query(Boolean.class).single();
    }

    /** After an earlier attempt without an answer, the likely reason is that this attempt already succeeded. */
    private void jobGone(SettleTask task) {
        done(task);
        if (task.kind().carriesAnswer() && task.attempts() > 1) {
            closeAnswered(task);
        } else {
            jdbc.sql("UPDATE dispatch SET state = 'CANCELLED', finished_at = now(), updated_at = now() WHERE id = ? AND state IN ('SETTLING', 'HELD')").param(task.dispatchId()).update();
        }
    }

    /** An answer waits until Zeebe offers the job again, unless that has just happened. A job given back needs nothing more. */
    private void notActivated(SettleTask task, String error) {
        if (task.kind() == SettleKind.HAND_BACK) {
            done(task);
            return;
        }
        jdbc.sql("""
                UPDATE settle_command SET state = CASE state WHEN 'OFFERED_AGAIN' THEN 'PENDING' ELSE 'WAITING_ACTIVATION' END, next_attempt_at = now(), last_error = left(?, 1024)
                WHERE id = ? AND state IN ('SENDING', 'OFFERED_AGAIN')""").params(error, task.id()).update();
    }

    /** The answer itself is unusable. A person has to look at it, because the work is done and must not be repeated. */
    private void rejected(SettleTask task, String error) {
        done(task);
        if (task.kind().carriesAnswer()) {
            int held = jdbc.sql("UPDATE dispatch SET state = 'HELD', hold_reason = left(?, 512), incident_raised = false, updated_at = now() WHERE id = ? AND state = 'SETTLING'")
                    .params(java.text.MessageFormat.format("Zeebe refused the answer: {0}", error), task.dispatchId()).update();
            if (held == 1) {
                jdbc.sql("INSERT INTO settle_command (dispatch_id, kind, payload, state) VALUES (?, 'RAISE_INCIDENT', jsonb_build_object('errorMessage', left(?, 512)), 'PENDING')")
                        .params(task.dispatchId(), error).update();
            }
        }
    }

    private void retry(SettleTask task, String error, Duration retryIn) {
        jdbc.sql("UPDATE settle_command SET state = 'PENDING', last_error = left(?, 1024), next_attempt_at = now() + make_interval(secs => ?) WHERE id = ? AND state IN ('SENDING', 'OFFERED_AGAIN')")
                .params(error, retryIn.toMillis() / 1000.0, task.id()).update();
    }

    private void addCommand(SettleTask task, SettleKind kind) {
        jdbc.sql("INSERT INTO settle_command (dispatch_id, kind, state) VALUES (?, ?, 'PENDING')").params(task.dispatchId(), kind.name()).update();
    }

    private void done(SettleTask task) {
        jdbc.sql("UPDATE settle_command SET state = 'DONE', done_at = now() WHERE id = ?").param(task.id()).update();
    }

    private void closeAnswered(SettleTask task) {
        jdbc.sql("""
                UPDATE dispatch SET finished_at = now(), updated_at = now(),
                       state = CASE result_type WHEN 'COMPLETE' THEN 'COMPLETED' WHEN 'FAIL' THEN 'FAILED' ELSE 'ERROR_THROWN' END
                WHERE id = ? AND state = 'SETTLING'""").param(task.dispatchId()).update();
    }
}
