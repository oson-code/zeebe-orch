package uz.osoncode.zeebeorch.ledger.store;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.text.MessageFormat;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;
import uz.osoncode.zeebeorch.ledger.enums.AnswerResult;
import uz.osoncode.zeebeorch.ledger.enums.ClaimResult;
import uz.osoncode.zeebeorch.ledger.enums.DispatchState;
import uz.osoncode.zeebeorch.ledger.enums.OfferResult;
import uz.osoncode.zeebeorch.ledger.enums.SettleKind;
import uz.osoncode.zeebeorch.ledger.model.Claim;
import uz.osoncode.zeebeorch.ledger.model.DispatchPlan;
import uz.osoncode.zeebeorch.ledger.model.JobRef;
import uz.osoncode.zeebeorch.ledger.model.LeasePolicy;
import uz.osoncode.zeebeorch.ledger.model.LeaseRef;
import uz.osoncode.zeebeorch.ledger.model.Offer;
import uz.osoncode.zeebeorch.ledger.model.OfferedJob;
import uz.osoncode.zeebeorch.ledger.model.ShadowTarget;
import uz.osoncode.zeebeorch.ledger.model.WorkerAnswer;
import uz.osoncode.zeebeorch.transport.envelope.DeliveryMode;
import uz.osoncode.zeebeorch.transport.envelope.EnvelopeCodec;
import uz.osoncode.zeebeorch.transport.envelope.JobEnvelope;
import uz.osoncode.zeebeorch.transport.envelope.LeaseTerms;

/**
 * The durable record of every run. All times come from the database clock, so replicas with skewed clocks agree.
 *
 * <p>Two locks decide every race. Offers of one job wait for each other on its {@code job_fence} row. Claims, answers,
 * expiry and eviction are single updates that name the state they expect, so the first to reach the {@code dispatch}
 * row wins and the others change nothing. {@link JobLocks} defines the order for transactions that need both.
 */
public final class DispatchLedger {

    private static final int HEARTBEATS_PER_LEASE = 6;

    private final JdbcClient jdbc;
    private final TransactionOperations transactions;
    private final LeaseTokens tokens = new LeaseTokens();
    private final EnvelopeCodec codec = new EnvelopeCodec();

    public DispatchLedger(JdbcClient jdbc, TransactionOperations transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    private record LiveRun(UUID id, DispatchState state, boolean incidentRaised) {
    }

    private record Fence(long epoch, int unclaimedAttempts) {
    }

    /**
     * Takes in a job from Zeebe. A job with a live run is never sent to a worker again.
     *
     * @param job  the job.
     * @param plan where to send it if it needs a new run.
     * @return what was done.
     */
    public Offer offer(OfferedJob job, DispatchPlan plan) {
        return transactions.execute(tx -> {
            Fence fence = lockFence(job.ref());
            closeFailedRun(job);
            Optional<LiveRun> live = findLiveRun(job.ref());
            if (live.isPresent() && !approvedInOperate(live.get())) {
                return attach(live.get(), job);
            }
            if (!lockRoute(plan)) {
                return new Offer(OfferResult.ROUTE_CHANGED, null);
            }
            live.ifPresent(run -> approveRerun(run.id()));
            return fence.unclaimedAttempts() >= plan.policy().maxUnclaimed() ? quarantine(job, plan, fence) : dispatch(job, plan, fence);
        });
    }

    /**
     * Reuses the live run of an offered job, if there is one. Call this before routing, so that a job in progress is
     * recognised even when no pool is available.
     *
     * @return the outcome, or empty when the job needs a new run.
     */
    public Optional<Offer> attachToLiveRun(OfferedJob job) {
        return transactions.execute(tx -> {
            lockFence(job.ref());
            closeFailedRun(job);
            return findLiveRun(job.ref()).filter(run -> !approvedInOperate(run)).map(run -> attach(run, job));
        });
    }

    /**
     * Claims a run, or extends the caller's claim. The first claim wins; everyone else is told to skip the message, and
     * so is the same worker when the broker delivers the message to it again.
     */
    public Claim claim(LeaseRef lease) {
        return transactions.execute(tx -> {
            boolean waited = JobLocks.lockJobThatWaited(jdbc, lease.dispatchId());
            Optional<Claim> held = extendClaim(lease);
            if (waited && held.isPresent()) {
                resetUnclaimedAttempts(lease.dispatchId());
            }
            return held.orElseGet(() -> refuseClaim(lease));
        });
    }

    private Optional<Claim> extendClaim(LeaseRef lease) {
        return jdbc.sql("""
                UPDATE dispatch SET state = 'CLAIMED', holder_worker_id = :worker, holder_claim_id = :claim, claimed_at = COALESCE(claimed_at, now()), grace_deadline = NULL,
                       lease_expires_at = now() + make_interval(secs => lease_ttl_seconds), updated_at = now()
                WHERE id = :id AND lease_token_hash = :hash AND fencing_epoch = :epoch
                  AND (state IN ('PENDING', 'PUBLISHED') OR (state IN ('CLAIMED', 'SUSPECT') AND holder_worker_id = :worker AND holder_claim_id = :claim))
                RETURNING lease_expires_at, cancel_requested""")
                .params(leaseParams(lease))
                .query((row, n) -> new Claim(ClaimResult.HELD_BY_CALLER, instant(row, "lease_expires_at"), row.getBoolean("cancel_requested")))
                .optional();
    }

    /**
     * Stores an answer together with the command that delivers it. Once this returns {@code ACCEPTED} the work is
     * never repeated, even if Zeebe is unreachable.
     */
    public AnswerResult answer(LeaseRef lease, WorkerAnswer answer) {
        String payload = JsonText.write(answer.payload());
        String fingerprint = LeaseTokens.fingerprint(MessageFormat.format("{0}:{1}", answer.type(), payload));
        return transactions.execute(tx -> {
            int stored = jdbc.sql("""
                    UPDATE dispatch SET state = 'SETTLING', result_type = :type, result_payload = :payload::jsonb, result_fingerprint = :fingerprint,
                           lease_expires_at = NULL, grace_deadline = NULL, updated_at = now()
                    WHERE id = :id AND lease_token_hash = :hash AND fencing_epoch = :epoch AND holder_worker_id = :worker AND holder_claim_id = :claim
                      AND state IN ('CLAIMED', 'SUSPECT')""")
                    .params(leaseParams(lease)).param("type", answer.type().name()).param("payload", payload).param("fingerprint", fingerprint).update();
            if (stored == 1) {
                addCommand(lease.dispatchId(), answer.type().settleKind(), payload, "PENDING");
                return AnswerResult.ACCEPTED;
            }
            return refuseAnswer(lease, answer, payload, fingerprint);
        });
    }

    /** Other retries than before prove that Zeebe got the failure of the last run, even if its reply is late or lost. */
    private void closeFailedRun(OfferedJob job) {
        jdbc.sql("""
                WITH closed AS (
                    UPDATE dispatch d SET state = 'FAILED', finished_at = now(), updated_at = now()
                    WHERE d.environment = ? AND d.job_key = ? AND d.state = 'SETTLING' AND d.result_type = 'FAIL' AND d.retries <> ?
                      AND EXISTS (SELECT 1 FROM settle_command c WHERE c.dispatch_id = d.id AND c.kind = 'FAIL' AND c.attempts > 0)
                    RETURNING d.id)
                UPDATE settle_command SET state = 'DONE', done_at = now() WHERE dispatch_id IN (SELECT id FROM closed) AND kind = 'FAIL' AND state <> 'DONE'""")
                .params(job.ref().environment(), job.ref().jobKey(), job.details().retries()).update();
    }

    /** Remembers that a worker changed the retries of its job, because a failure counts down from there. */
    public void retriesChanged(UUID dispatchId, int retries) {
        jdbc.sql("UPDATE dispatch SET retries = ?, updated_at = now() WHERE id = ?").params(retries, dispatchId).update();
    }

    private Offer attach(LiveRun run, OfferedJob job) {
        // Zeebe offers no job that is in an incident
        jdbc.sql("UPDATE dispatch SET native_lease_token = ?, zeebe_deadline = ?, retries = ?, incident_raised = false, updated_at = now() WHERE id = ?")
                .params(job.nativeLeaseToken(), Timestamp.from(job.zeebeDeadline()), job.details().retries(), run.id()).update();
        // a command that is being sent right now is not sent a second time: its outcome decides what the new offer needs
        int waiting = jdbc.sql("""
                UPDATE settle_command SET state = CASE WHEN state IN ('SENDING', 'OFFERED_AGAIN') THEN 'OFFERED_AGAIN' ELSE 'PENDING' END,
                       next_attempt_at = CASE WHEN state IN ('SENDING', 'OFFERED_AGAIN') THEN next_attempt_at ELSE now() END
                WHERE dispatch_id = ? AND state <> 'DONE' AND kind <> 'REOPEN'""").param(run.id()).update();
        // Zeebe offering the job proves that it was reopened
        jdbc.sql("UPDATE settle_command SET state = 'DONE', done_at = now() WHERE dispatch_id = ? AND state <> 'DONE' AND kind = 'REOPEN'").param(run.id()).update();
        return new Offer(run.state() == DispatchState.SETTLING && waiting > 0 ? OfferResult.ANSWER_REDELIVERED : OfferResult.ATTACHED, run.id());
    }

    /** Once the incident is raised, only a person resolving it in Operate can make Zeebe offer the job again. */
    private static boolean approvedInOperate(LiveRun run) {
        return run.state() == DispatchState.HELD && run.incidentRaised();
    }

    private void approveRerun(UUID dispatchId) {
        jdbc.sql("UPDATE dispatch SET state = 'RERUN_APPROVED', decided_by = 'operate', finished_at = now(), updated_at = now() WHERE id = ?").param(dispatchId).update();
        jdbc.sql("DELETE FROM effect_journal e USING dispatch d WHERE d.id = ? AND e.environment = d.environment AND e.job_key = d.job_key AND e.state = 'STARTED'")
                .param(dispatchId).update();
    }

    private Offer dispatch(OfferedJob job, DispatchPlan plan, Fence fence) {
        UUID id = UUID.randomUUID();
        String token = tokens.create();
        long epoch = raiseEpoch(job.ref());
        int attempt = countRuns(job.ref()) + 1;
        dropOldCommands(job.ref());
        insertRun(id, job, plan, epoch, attempt, LeaseTokens.hash(token), DispatchState.PENDING);
        Instant claimBy = jdbc.sql("SELECT claim_deadline FROM dispatch WHERE id = ?").param(id).query((row, n) -> instant(row, "claim_deadline")).single();
        addToOutbox(id, plan.transport(), plan.destination(), envelope(job, plan, id, token, epoch, attempt, claimBy, DeliveryMode.ACTIVE));
        for (ShadowTarget shadow : plan.shadows()) {
            addToOutbox(null, shadow.transport(), shadow.destination(), envelope(job, plan, UUID.randomUUID(), null, epoch, attempt, claimBy, DeliveryMode.SHADOW));
        }
        return new Offer(OfferResult.DISPATCHED, id);
    }

    private Offer quarantine(OfferedJob job, DispatchPlan plan, Fence fence) {
        UUID id = UUID.randomUUID();
        dropOldCommands(job.ref());
        insertRun(id, job, plan, raiseEpoch(job.ref()), countRuns(job.ref()) + 1, new byte[0], DispatchState.QUARANTINED);
        String reason = MessageFormat.format("no worker claimed the job in {0} attempts", fence.unclaimedAttempts());
        jdbc.sql("UPDATE dispatch SET hold_reason = ?, finished_at = now() WHERE id = ?").params(reason, id).update();
        addCommand(id, SettleKind.RAISE_INCIDENT, JsonText.write(Map.of("errorMessage", reason)), "PENDING");
        // resolving the incident starts counting afresh
        jdbc.sql("UPDATE job_fence SET unclaimed_attempts = 0 WHERE environment = ? AND job_key = ?").params(job.ref().environment(), job.ref().jobKey()).update();
        return new Offer(OfferResult.QUARANTINED, id);
    }

    /**
     * What earlier runs still wanted from Zeebe is settled, because Zeebe offers the job again. Sent late it would hit the new
     * run: a request to reopen the job would resolve the next incident without anyone's approval.
     */
    private void dropOldCommands(JobRef job) {
        jdbc.sql("""
                WITH earlier AS (SELECT id FROM dispatch WHERE environment = ? AND job_key = ? ORDER BY id FOR UPDATE)
                UPDATE settle_command SET state = 'DONE', done_at = now() WHERE state <> 'DONE' AND dispatch_id IN (SELECT id FROM earlier)""")
                .params(job.environment(), job.jobKey()).update();
    }

    private JobEnvelope envelope(OfferedJob job, DispatchPlan plan, UUID id, String token, long epoch, int attempt, Instant claimBy, DeliveryMode mode) {
        int ttl = (int) plan.policy().leaseTtl().toSeconds();
        LeaseTerms terms = new LeaseTerms(claimBy, ttl, Math.max(1, ttl / HEARTBEATS_PER_LEASE));
        return new JobEnvelope(JobEnvelope.SPEC_VERSION, mode, id, token, epoch, attempt, idempotencyKey(job.ref()), job.ref().environment(), job.tenantId(),
                job.jobType(), job.ref().jobKey(), claimBy, terms, job.details(), plan.traceparent(), plan.tracestate(), job.headers(), job.variables());
    }

    /** @return the key that stays the same for every run of a job. */
    public static String idempotencyKey(JobRef job) {
        return MessageFormat.format("{0}:{1}", job.environment(), String.valueOf(job.jobKey()));
    }

    private Fence lockFence(JobRef job) {
        jdbc.sql("INSERT INTO job_fence (environment, job_key) VALUES (?, ?) ON CONFLICT DO NOTHING").params(job.environment(), job.jobKey()).update();
        return jdbc.sql("SELECT epoch, unclaimed_attempts FROM job_fence WHERE environment = ? AND job_key = ? FOR UPDATE").params(job.environment(), job.jobKey())
                .query((row, n) -> new Fence(row.getLong(1), row.getInt(2))).single();
    }

    private int countRuns(JobRef job) {
        return jdbc.sql("SELECT count(*) FROM dispatch WHERE environment = ? AND job_key = ?").params(job.environment(), job.jobKey()).query(Integer.class).single();
    }

    private long raiseEpoch(JobRef job) {
        return jdbc.sql("UPDATE job_fence SET epoch = epoch + 1, updated_at = now() WHERE environment = ? AND job_key = ? RETURNING epoch")
                .params(job.environment(), job.jobKey()).query(Long.class).single();
    }

    /** Holds the route still until commit, so a drain or weight change cannot slip in between decision and dispatch. */
    private boolean lockRoute(DispatchPlan plan) {
        return jdbc.sql("SELECT route_version FROM route WHERE id = ? FOR SHARE").param(plan.routeId()).query(Long.class).optional()
                .filter(version -> version == plan.routeVersion()).isPresent();
    }

    private Optional<LiveRun> findLiveRun(JobRef job) {
        return jdbc.sql("""
                SELECT id, state, incident_raised FROM dispatch
                WHERE environment = ? AND job_key = ? AND state IN ('PENDING', 'PUBLISHED', 'CLAIMED', 'SUSPECT', 'HELD', 'SETTLING') FOR UPDATE""")
                .params(job.environment(), job.jobKey())
                .query((row, n) -> new LiveRun(row.getObject(1, UUID.class), DispatchState.valueOf(row.getString(2)), row.getBoolean(3))).optional();
    }

    private void insertRun(UUID id, OfferedJob job, DispatchPlan plan, long epoch, int attempt, byte[] tokenHash, DispatchState state) {
        LeasePolicy policy = plan.policy();
        jdbc.sql("""
                INSERT INTO dispatch (id, environment, tenant_id, job_type, job_key, job_kind, listener_event, process_instance_key, bpmn_process_id, element_id,
                    element_instance_key, retries, route_id, route_version, pool_id, attempt, fencing_epoch, lease_token_hash, native_lease_token, state, rerun_policy,
                    lease_ttl_seconds, reconnect_grace_seconds, zeebe_timeout_seconds, claim_deadline, zeebe_deadline, traceparent, tracestate, previous_dispatch_id)
                VALUES (:id, :environment, :tenant, :type, :key, :kind, :event, :instance, :process, :element, :elementInstance, :retries, :route, :routeVersion, :pool,
                    :attempt, :epoch, :hash, :native, :state, :rerun, :ttl, :grace, :zeebeTimeout, now() + make_interval(secs => :claim), :zeebeDeadline, :traceparent, :tracestate,
                    (SELECT id FROM dispatch WHERE environment = :environment AND job_key = :key ORDER BY fencing_epoch DESC LIMIT 1))""")
                .param("id", id).param("environment", job.ref().environment()).param("tenant", job.tenantId()).param("type", job.jobType()).param("key", job.ref().jobKey())
                .param("kind", job.details().kind().name()).param("event", job.details().listenerEvent()).param("instance", job.details().processInstanceKey())
                .param("process", job.details().bpmnProcessId()).param("element", job.details().elementId()).param("elementInstance", job.details().elementInstanceKey())
                .param("retries", job.details().retries()).param("route", plan.routeId()).param("routeVersion", plan.routeVersion()).param("pool", plan.poolId())
                .param("attempt", attempt).param("epoch", epoch).param("hash", tokenHash).param("native", job.nativeLeaseToken()).param("state", state.name()).param("rerun", policy.rerunPolicy().name())
                .param("ttl", policy.leaseTtl().toSeconds()).param("grace", policy.reconnectGrace().toSeconds()).param("zeebeTimeout", policy.zeebeTimeout().toSeconds())
                .param("claim", policy.claimTimeout().toSeconds()).param("zeebeDeadline", Timestamp.from(job.zeebeDeadline()))
                .param("traceparent", plan.traceparent()).param("tracestate", plan.tracestate()).update();
    }

    private void addToOutbox(UUID dispatchId, String transport, String destination, JobEnvelope envelope) {
        jdbc.sql("INSERT INTO dispatch_outbox (dispatch_id, transport, destination, envelope) VALUES (?, ?, ?, ?::jsonb)")
                .params(dispatchId, transport, destination, codec.toJson(envelope)).update();
    }

    private void addCommand(UUID dispatchId, SettleKind kind, String payload, String state) {
        jdbc.sql("INSERT INTO settle_command (dispatch_id, kind, payload, state) VALUES (?, ?, ?::jsonb, ?)").params(dispatchId, kind.name(), payload, state).update();
    }

    private void resetUnclaimedAttempts(UUID dispatchId) {
        jdbc.sql("""
                UPDATE job_fence f SET unclaimed_attempts = 0 FROM dispatch d
                WHERE d.id = ? AND f.environment = d.environment AND f.job_key = d.job_key""").param(dispatchId).update();
    }

    private Claim refuseClaim(LeaseRef lease) {
        ClaimResult reason = jdbc.sql("SELECT state IN ('CLAIMED', 'SUSPECT') AND fencing_epoch = ? AND lease_token_hash = ? FROM dispatch WHERE id = ?")
                .params(lease.fencingEpoch(), LeaseTokens.hash(lease.leaseToken()), lease.dispatchId()).query(Boolean.class).optional()
                .map(other -> other ? ClaimResult.HELD_BY_OTHER : ClaimResult.STALE).orElse(ClaimResult.UNKNOWN);
        return new Claim(reason, null, false);
    }

    private AnswerResult refuseAnswer(LeaseRef lease, WorkerAnswer answer, String payload, String fingerprint) {
        record Run(DispatchState state, boolean claimed, boolean byCaller, String fingerprint, boolean sameLease, boolean sameToken) {
        }
        Optional<Run> found = jdbc.sql("""
                SELECT state, holder_claim_id IS NOT NULL, holder_worker_id = :worker AND holder_claim_id = :claim, result_fingerprint, fencing_epoch = :epoch AND lease_token_hash = :hash AS same_lease, lease_token_hash = :hash AS same_token
                FROM dispatch WHERE id = :id FOR UPDATE""")
                .params(leaseParams(lease))
                .query((row, n) -> new Run(DispatchState.valueOf(row.getString(1)), row.getBoolean(2), row.getBoolean(3), row.getString(4), row.getBoolean(5), row.getBoolean(6))).optional();
        if (found.isEmpty()) {
            return AnswerResult.UNKNOWN;
        }
        Run run = found.get();
        if (run.sameToken() && run.byCaller() && run.state() == DispatchState.HELD) {
            keepAsEvidence(lease.dispatchId(), answer, payload);
        }
        if (!run.sameLease()) {
            return AnswerResult.STALE;
        }
        if (run.byCaller() && run.fingerprint() != null) {
            return run.fingerprint().equals(fingerprint) ? AnswerResult.REPEATED : AnswerResult.ALREADY_SETTLED;
        }
        return !run.claimed() && run.state().live() ? AnswerResult.NOT_CLAIMED : AnswerResult.STALE;
    }

    /** The answer is refused, but it tells the person deciding about the job what really happened. */
    private void keepAsEvidence(UUID dispatchId, WorkerAnswer answer, String payload) {
        jdbc.sql("UPDATE dispatch SET late_result = jsonb_build_object('type', ?::text, 'payload', ?::jsonb, 'receivedAt', now()), updated_at = now() WHERE id = ?")
                .params(answer.type().name(), payload, dispatchId).update();
    }

    private static Map<String, Object> leaseParams(LeaseRef lease) {
        return Map.of("id", lease.dispatchId(), "hash", LeaseTokens.hash(lease.leaseToken()), "epoch", lease.fencingEpoch(), "worker", lease.workerId(), "claim", lease.claimId());
    }

    static Instant instant(ResultSet row, String column) throws SQLException {
        Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    /** @return the live runs a worker holds. */
    public long countHeldBy(String workerId) {
        return jdbc.sql("SELECT count(*) FROM dispatch WHERE holder_worker_id = ? AND state IN ('CLAIMED', 'SUSPECT')").param(workerId).query(Long.class).single();
    }

    /** @return jobs of one type that no worker has claimed. */
    public long countWaiting(String environment, String tenantId, String jobType) {
        return jdbc.sql("SELECT count(*) FROM dispatch WHERE environment = ? AND tenant_id = ? AND job_type = ? AND state IN ('PENDING', 'PUBLISHED')")
                .params(environment, tenantId, jobType).query(Long.class).single();
    }

    /** @return messages of a pool that no worker has claimed. This is the queue depth, whatever the broker reports. */
    public long countUnclaimed(UUID poolId) {
        return jdbc.sql("SELECT count(*) FROM dispatch WHERE pool_id = ? AND state IN ('PENDING', 'PUBLISHED')").param(poolId).query(Long.class).single();
    }

    /** @return the state of a run. */
    public Optional<DispatchState> stateOf(UUID dispatchId) {
        return jdbc.sql("SELECT state FROM dispatch WHERE id = ?").param(dispatchId).query(String.class).optional().map(DispatchState::valueOf);
    }

    /** @return the runs of a job, oldest first. */
    public List<UUID> runsOf(JobRef job) {
        return jdbc.sql("SELECT id FROM dispatch WHERE environment = ? AND job_key = ? ORDER BY fencing_epoch").params(job.environment(), job.jobKey()).query(UUID.class).list();
    }
}
