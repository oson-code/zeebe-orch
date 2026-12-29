package uz.osoncode.zeebeorch.ledger.store;

import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;
import uz.osoncode.zeebeorch.ledger.enums.AnswerType;
import uz.osoncode.zeebeorch.ledger.enums.HoldDecision;
import uz.osoncode.zeebeorch.ledger.enums.IncidentKnowledge;
import uz.osoncode.zeebeorch.ledger.enums.SettleOutcome;
import uz.osoncode.zeebeorch.ledger.exception.HoldDecisionException;
import uz.osoncode.zeebeorch.ledger.model.JobRef;
import uz.osoncode.zeebeorch.ledger.model.LeaseRef;
import uz.osoncode.zeebeorch.ledger.model.LockRenewal;

/**
 * Everything that happens when time passes, a worker is lost, or a person decides. The rule throughout: a run that a
 * worker started is repeated only when its job type is marked safe or a person approves.
 */
public final class RecoveryStore {

    private static final String REAPER = "reaper";

    private final JdbcClient jdbc;
    private final TransactionOperations transactions;

    public RecoveryStore(JdbcClient jdbc, TransactionOperations transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    /**
     * Marks that the reaper runs. After a gap, every worker gets its full time again, because its heartbeats could not
     * arrive while the orchestrator was down.
     *
     * @param maxGap the longest normal pause between two runs.
     * @return whether an outage was detected.
     */
    public boolean noteReaperRun(Duration maxGap) {
        return transactions.execute(tx -> {
            jdbc.sql("INSERT INTO scheduler_state (name, last_run_at) VALUES (?, now()) ON CONFLICT DO NOTHING").param(REAPER).update();
            boolean outage = jdbc.sql("SELECT last_run_at < now() - make_interval(secs => ?) FROM scheduler_state WHERE name = ? FOR UPDATE")
                    .params(maxGap.toMillis() / 1000.0, REAPER).query(Boolean.class).single();
            if (outage) {
                jdbc.sql("""
                        UPDATE dispatch SET updated_at = now(),
                               lease_expires_at = CASE WHEN state = 'CLAIMED' THEN now() + make_interval(secs => lease_ttl_seconds) ELSE lease_expires_at END,
                               grace_deadline = CASE WHEN state = 'SUSPECT' THEN now() + make_interval(secs => reconnect_grace_seconds) ELSE grace_deadline END,
                               claim_deadline = CASE WHEN state IN ('PENDING', 'PUBLISHED') THEN GREATEST(claim_deadline, now() + make_interval(secs => lease_ttl_seconds)) ELSE claim_deadline END
                        WHERE id IN (SELECT id FROM dispatch WHERE state IN ('PENDING', 'PUBLISHED', 'CLAIMED', 'SUSPECT') ORDER BY id FOR UPDATE)""").update();
                // the time to finish their jobs stood still as well, and what they finished meanwhile still has to arrive
                jdbc.sql("""
                        UPDATE worker w SET last_heartbeat_at = CASE WHEN w.state = 'DRAINING' THEN w.last_heartbeat_at ELSE now() END,
                               drain_deadline = GREATEST(w.drain_deadline + (now() - s.last_run_at), CASE WHEN w.drain_deadline IS NOT NULL THEN now() + interval '1 minute' END)
                        FROM scheduler_state s WHERE s.name = ? AND w.state IN ('REGISTERED', 'ACTIVE', 'DEGRADED', 'DRAINING')""").param(REAPER).update();
            }
            jdbc.sql("UPDATE scheduler_state SET last_run_at = now() WHERE name = ?").param(REAPER).update();
            return outage;
        });
    }

    /** Gives back jobs no worker claimed in time. Nobody started them, so sending them again is safe. */
    public List<UUID> expireUnclaimed(int limit) {
        return transactions.execute(tx -> {
            List<UUID> late = lockFound(jdbc.sql("SELECT id FROM dispatch WHERE state IN ('PENDING', 'PUBLISHED') AND claim_deadline <= now() LIMIT ?").param(limit),
                    "state IN ('PENDING', 'PUBLISHED') AND claim_deadline <= now()");
            late.forEach(this::expire);
            return late;
        });
    }

    /**
     * Counts a job that no pool could take. Shares its counter with jobs nobody claimed: both mean "no worker".
     *
     * @return how often in a row this happened.
     */
    public int countWithoutTarget(JobRef job) {
        return jdbc.sql("""
                INSERT INTO job_fence (environment, job_key, unclaimed_attempts) VALUES (?, ?, 1)
                ON CONFLICT (environment, job_key) DO UPDATE SET unclaimed_attempts = job_fence.unclaimed_attempts + 1, updated_at = now()
                RETURNING unclaimed_attempts""").params(job.environment(), job.jobKey()).query(Integer.class).single();
    }

    /** Starts counting afresh, after an incident was raised for the job. */
    public void forgetWithoutTarget(JobRef job) {
        jdbc.sql("UPDATE job_fence SET unclaimed_attempts = 0 WHERE environment = ? AND job_key = ?").params(job.environment(), job.jobKey()).update();
    }

    /** Marks runs whose worker went silent. They are not over: the worker may come back. */
    public List<UUID> suspectSilent(int limit) {
        return jdbc.sql("""
                UPDATE dispatch SET state = 'SUSPECT', grace_deadline = now() + make_interval(secs => reconnect_grace_seconds), updated_at = now()
                WHERE id IN (SELECT id FROM dispatch WHERE state = 'CLAIMED' AND lease_expires_at <= now() LIMIT ? FOR UPDATE SKIP LOCKED)
                RETURNING id""").param(limit).query(UUID.class).list();
    }

    /** Ends the wait for silent workers: holds the job, or runs it again when marked safe. */
    public List<UUID> giveUpSilent(int limit) {
        return transactions.execute(tx -> {
            List<UUID> lost = lockFound(jdbc.sql("SELECT id FROM dispatch WHERE state = 'SUSPECT' AND grace_deadline <= now() LIMIT ?").param(limit), "state = 'SUSPECT' AND grace_deadline <= now()");
            lost.forEach(id -> loseWorker(id, "the worker stopped responding"));
            return lost;
        });
    }

    /**
     * Fences off an evicted worker. Its later answers are refused, because every run it held gets a new epoch.
     *
     * @return the runs it held.
     */
    public List<UUID> evict(String workerId) {
        return transactions.execute(tx -> {
            List<UUID> held = lockFound(jdbc.sql("SELECT id FROM dispatch WHERE holder_worker_id = ? AND state IN ('CLAIMED', 'SUSPECT')").param(workerId), "state IN ('CLAIMED', 'SUSPECT')");
            held.forEach(id -> loseWorker(id, MessageFormat.format("worker {0} was evicted", workerId)));
            return held;
        });
    }

    /**
     * Ends a run whose worker says that it cannot tell what happened: holds the job, or runs it again when marked safe.
     *
     * @return false when the caller does not hold the job any more.
     */
    public boolean abandon(LeaseRef lease, String reason) {
        return transactions.execute(tx -> {
            JobLocks.lockJobs(jdbc, List.of(lease.dispatchId()));
            boolean held = LeaseCheck.passes(jdbc, lease);
            if (held) {
                loseWorker(lease.dispatchId(), reason);
            }
            return held;
        });
    }

    /** Holds a run at once, for example after a run-once step was left in doubt. */
    public void hold(UUID dispatchId, String reason) {
        transactions.executeWithoutResult(tx -> {
            JobLocks.lockJobs(jdbc, List.of(dispatchId));
            int held = jdbc.sql("UPDATE dispatch SET state = 'HELD', hold_reason = left(?, 512), grace_deadline = NULL, lease_expires_at = NULL, updated_at = now() WHERE id = ? AND state IN ('CLAIMED', 'SUSPECT')")
                    .params(reason, dispatchId).update();
            if (held == 1) {
                raiseEpoch(dispatchId);
                addIncident(dispatchId, reason);
            }
        });
    }

    /**
     * Carries out a person's decision about a held job.
     *
     * @param payload the result for {@link HoldDecision#COMPLETE}; ignored otherwise.
     * @throws HoldDecisionException when the job is no longer held.
     */
    public void decide(UUID dispatchId, HoldDecision decision, Map<String, Object> payload, String decidedBy) {
        transactions.executeWithoutResult(tx -> {
            boolean raised = jdbc.sql("SELECT incident_raised FROM dispatch WHERE id = ? AND state = 'HELD' FOR UPDATE").param(dispatchId).query(Boolean.class).optional()
                    .orElseThrow(() -> new HoldDecisionException("the job is not held any more"));
            IncidentKnowledge incident = raised ? IncidentKnowledge.RAISED : attemptedIncident(dispatchId);
            jdbc.sql("UPDATE dispatch SET decided_by = ?, updated_at = now() WHERE id = ?").params(decidedBy, dispatchId).update();
            // an incident that was not raised yet is not wanted any more
            jdbc.sql("UPDATE settle_command SET state = 'DONE', done_at = now() WHERE dispatch_id = ? AND kind = 'RAISE_INCIDENT' AND state <> 'DONE'").param(dispatchId).update();
            switch (decision) {
                case RERUN -> rerun(dispatchId, incident);
                case COMPLETE -> completeByHand(dispatchId, incident, payload);
                case FAIL -> failByHand(dispatchId, incident);
            }
        });
    }

    /** An attempt without a reply may have raised the incident. */
    private IncidentKnowledge attemptedIncident(UUID dispatchId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM settle_command WHERE dispatch_id = ? AND kind = 'RAISE_INCIDENT' AND state <> 'DONE' AND attempts > 0)").param(dispatchId).query(Boolean.class).single()
                ? IncidentKnowledge.UNCLEAR : IncidentKnowledge.NOT_RAISED;
    }

    /**
     * Takes Zeebe locks that have used up half of their time. Locks of running jobs are also taken at regular times,
     * because Zeebe's reply is how the orchestrator learns that a process was cancelled.
     *
     * @param hideFor    how long other replicas leave a taken lock alone.
     * @param checkEvery how often to look after a running job.
     * @param without    environments to leave out.
     */
    public List<LockRenewal> takeLocksToRenew(int limit, Duration hideFor, Duration checkEvery, Set<String> without) {
        return jdbc.sql("""
                UPDATE dispatch SET next_renewal_at = now() + make_interval(secs => LEAST(:hide, zeebe_timeout_seconds / 2.0))
                WHERE id IN (SELECT id FROM dispatch
                             WHERE next_renewal_at <= now() AND NOT cancel_requested AND environment <> ALL (:without)
                               AND ((state IN ('PENDING', 'PUBLISHED', 'CLAIMED', 'SUSPECT', 'SETTLING') AND zeebe_deadline < now() + make_interval(secs => zeebe_timeout_seconds / 2.0))
                                 OR (state IN ('CLAIMED', 'SUSPECT') AND claimed_at <= now() - make_interval(secs => :check)))
                             ORDER BY zeebe_deadline LIMIT :limit FOR UPDATE SKIP LOCKED)
                RETURNING id, environment, job_key, native_lease_token, zeebe_timeout_seconds""").param("without", without.toArray(String[]::new)).param("hide", seconds(hideFor)).param("check", seconds(checkEvery)).param("limit", limit)
                .query((row, n) -> new LockRenewal(row.getObject("id", UUID.class), new JobRef(row.getString("environment"), row.getLong("job_key")),
                        row.getString("native_lease_token"), Duration.ofSeconds(row.getInt("zeebe_timeout_seconds")))).list();
    }

    /** Records the result of extending a Zeebe lock. A job that is gone means its process was cancelled. */
    public void lockRenewed(LockRenewal renewal, SettleOutcome outcome, Duration checkEvery) {
        transactions.executeWithoutResult(tx -> {
            if (outcome == SettleOutcome.ACCEPTED) {
                jdbc.sql("""
                        UPDATE dispatch SET zeebe_deadline = now() + make_interval(secs => zeebe_timeout_seconds),
                               next_renewal_at = now() + make_interval(secs => LEAST(?, zeebe_timeout_seconds / 2.0)) WHERE id = ?""").params(seconds(checkEvery), renewal.dispatchId()).update();
            }
            if (outcome == SettleOutcome.JOB_GONE) {
                jdbc.sql("UPDATE dispatch SET state = 'CANCELLED', finished_at = now(), updated_at = now() WHERE id = ? AND state IN ('PENDING', 'PUBLISHED')").param(renewal.dispatchId()).update();
                jdbc.sql("UPDATE dispatch SET cancel_requested = true, updated_at = now() WHERE id = ? AND state IN ('CLAIMED', 'SUSPECT')").param(renewal.dispatchId()).update();
                endWaitingAnswer(renewal.dispatchId());
            }
        });
    }

    /** Zeebe refused this answer until it offers the job again, which it will not do any more. */
    private void endWaitingAnswer(UUID dispatchId) {
        int ended = jdbc.sql("""
                UPDATE dispatch d SET state = 'CANCELLED', finished_at = now(), updated_at = now() WHERE d.id = ? AND d.state = 'SETTLING'
                  AND EXISTS (SELECT 1 FROM settle_command c WHERE c.dispatch_id = d.id AND c.state = 'WAITING_ACTIVATION')""").param(dispatchId).update();
        if (ended == 1) {
            jdbc.sql("UPDATE settle_command SET state = 'DONE', done_at = now() WHERE dispatch_id = ? AND state <> 'DONE'").param(dispatchId).update();
        }
    }

    private void loseWorker(UUID dispatchId, String reason) {
        raiseEpoch(dispatchId);
        boolean mayRerun = jdbc.sql("""
                SELECT d.rerun_policy = 'RERUN' AND NOT EXISTS (SELECT 1 FROM effect_journal e WHERE e.environment = d.environment AND e.job_key = d.job_key AND e.state = 'STARTED')
                FROM dispatch d WHERE d.id = ?""").param(dispatchId).query(Boolean.class).single();
        if (mayRerun) {
            jdbc.sql("UPDATE dispatch SET state = 'LOST', hold_reason = left(?, 512), finished_at = now(), updated_at = now() WHERE id = ?").params(reason, dispatchId).update();
            addCommand(dispatchId, "HAND_BACK");
        } else {
            jdbc.sql("UPDATE dispatch SET state = 'HELD', hold_reason = left(?, 512), grace_deadline = NULL, lease_expires_at = NULL, updated_at = now() WHERE id = ?").params(reason, dispatchId).update();
            addIncident(dispatchId, reason);
        }
    }

    /**
     * Locks runs together with their jobs, jobs first. That takes a moment, so whether each run still qualifies is checked again.
     *
     * @param found     finds the runs, without locking them.
     * @param condition what must still be true. Fixed text, never input.
     */
    private List<UUID> lockFound(JdbcClient.StatementSpec found, String condition) {
        List<UUID> ids = found.query(UUID.class).list();
        if (ids.isEmpty()) {
            return ids;
        }
        JobLocks.lockJobs(jdbc, ids);
        return jdbc.sql(MessageFormat.format("SELECT id FROM dispatch WHERE id IN (:ids) AND {0} ORDER BY id FOR UPDATE", condition)).param("ids", ids).query(UUID.class).list();
    }

    private void expire(UUID dispatchId) {
        jdbc.sql("UPDATE dispatch SET state = 'EXPIRED', finished_at = now(), updated_at = now() WHERE id = ?").param(dispatchId).update();
        jdbc.sql("DELETE FROM dispatch_outbox WHERE dispatch_id = ?").param(dispatchId).update();
        jdbc.sql("UPDATE job_fence f SET unclaimed_attempts = unclaimed_attempts + 1 FROM dispatch d WHERE d.id = ? AND f.environment = d.environment AND f.job_key = d.job_key").param(dispatchId).update();
        addCommand(dispatchId, "HAND_BACK");
    }

    private void rerun(UUID dispatchId, IncidentKnowledge incident) {
        jdbc.sql("UPDATE dispatch SET state = 'RERUN_APPROVED', finished_at = now() WHERE id = ?").param(dispatchId).update();
        // the person has judged the unfinished step, so the new run may do it again
        jdbc.sql("DELETE FROM effect_journal e USING dispatch d WHERE d.id = ? AND e.environment = d.environment AND e.job_key = d.job_key AND e.state = 'STARTED'").param(dispatchId).update();
        if (incident != IncidentKnowledge.RAISED) {
            addCommand(dispatchId, "HAND_BACK");
        }
        reopen(dispatchId, incident);
    }

    /** With an incident open Zeebe takes no answer, so the job is reopened and the answer waits for its next offer. */
    private void completeByHand(UUID dispatchId, IncidentKnowledge incident, Map<String, Object> payload) {
        String json = JsonText.write(payload);
        jdbc.sql("UPDATE dispatch SET state = 'SETTLING', result_type = ?, result_payload = ?::jsonb WHERE id = ?").params(AnswerType.COMPLETE.name(), json, dispatchId).update();
        jdbc.sql("INSERT INTO settle_command (dispatch_id, kind, payload, state) VALUES (?, 'COMPLETE', ?::jsonb, ?)").params(dispatchId, json, incident == IncidentKnowledge.RAISED ? "WAITING_ACTIVATION" : "PENDING").update();
        reopen(dispatchId, incident);
    }

    /** The run stays alive until Zeebe knows. Otherwise its lock could end first, and the job would be offered and start again. */
    private void failByHand(UUID dispatchId, IncidentKnowledge incident) {
        if (incident == IncidentKnowledge.RAISED) {
            jdbc.sql("UPDATE dispatch SET state = 'FAILED', finished_at = now() WHERE id = ?").param(dispatchId).update();
            return;
        }
        jdbc.sql("UPDATE dispatch SET state = 'SETTLING', result_type = 'FAIL', result_payload = jsonb_build_object('retries', 0, 'errorMessage', COALESCE(hold_reason, 'failed by hand')) WHERE id = ?")
                .param(dispatchId).update();
        jdbc.sql("INSERT INTO settle_command (dispatch_id, kind, payload, state) SELECT id, 'FAIL', result_payload, 'PENDING' FROM dispatch WHERE id = ?").param(dispatchId).update();
    }

    /** Without an incident this does nothing, and it ends when Zeebe offers the job again. */
    private void reopen(UUID dispatchId, IncidentKnowledge incident) {
        if (incident != IncidentKnowledge.NOT_RAISED) {
            addCommand(dispatchId, "REOPEN");
        }
    }

    private static double seconds(Duration duration) {
        return duration.toMillis() / 1000.0;
    }

    private void raiseEpoch(UUID dispatchId) {
        jdbc.sql("""
                WITH raised AS (
                    UPDATE job_fence f SET epoch = epoch + 1, updated_at = now() FROM dispatch d
                    WHERE d.id = :id AND f.environment = d.environment AND f.job_key = d.job_key RETURNING f.epoch)
                UPDATE dispatch SET fencing_epoch = raised.epoch FROM raised WHERE dispatch.id = :id""").param("id", dispatchId).update();
    }

    private void addIncident(UUID dispatchId, String reason) {
        jdbc.sql("INSERT INTO settle_command (dispatch_id, kind, payload, state) VALUES (?, 'RAISE_INCIDENT', jsonb_build_object('errorMessage', ?::text), 'PENDING')").params(dispatchId, reason).update();
    }

    private void addCommand(UUID dispatchId, String kind) {
        jdbc.sql("INSERT INTO settle_command (dispatch_id, kind, state) VALUES (?, ?, 'PENDING')").params(dispatchId, kind).update();
    }
}
