package uz.osoncode.zeebeorch.ledger.store;

import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.ledger.LedgerDatabase;
import uz.osoncode.zeebeorch.ledger.enums.AnswerType;
import uz.osoncode.zeebeorch.ledger.enums.DispatchState;
import uz.osoncode.zeebeorch.ledger.enums.RerunPolicy;
import uz.osoncode.zeebeorch.ledger.enums.SettleOutcome;
import uz.osoncode.zeebeorch.ledger.model.DispatchPlan;
import uz.osoncode.zeebeorch.ledger.model.JobRef;
import uz.osoncode.zeebeorch.ledger.model.LeasePolicy;
import uz.osoncode.zeebeorch.ledger.model.LeaseRef;
import uz.osoncode.zeebeorch.ledger.model.Offer;
import uz.osoncode.zeebeorch.ledger.model.OfferedJob;
import uz.osoncode.zeebeorch.ledger.model.SettleTask;
import uz.osoncode.zeebeorch.ledger.model.WorkerAnswer;
import uz.osoncode.zeebeorch.transport.envelope.EnvelopeCodec;
import uz.osoncode.zeebeorch.transport.envelope.JobDetails;
import uz.osoncode.zeebeorch.transport.envelope.JobEnvelope;
import uz.osoncode.zeebeorch.transport.envelope.JobKind;

/** A ledger on its own database, with one route and one pool. Time is moved by rewriting deadlines, never by sleeping. */
final class LedgerFixture implements AutoCloseable {

    static final WorkerAnswer DONE = new WorkerAnswer(AnswerType.COMPLETE, Map.of("variables", Map.of("ok", true)));
    static final WorkerAnswer BROKEN = new WorkerAnswer(AnswerType.FAIL, Map.of("errorMessage", "broken"));
    static final WorkerAnswer OTHER = new WorkerAnswer(AnswerType.COMPLETE, Map.of("variables", Map.of("ok", false)));

    private static final AtomicLong JOB_KEYS = new AtomicLong(2251799813685249L);

    final HikariDataSource dataSource;
    final JdbcClient jdbc;
    final DispatchLedger ledger;
    final OutboxStore outbox;
    final SettleStore settle;
    final RecoveryStore recovery;
    final EffectStore effects;
    final UUID route;
    final UUID pool;

    LedgerFixture(String database) {
        dataSource = LedgerDatabase.migrated(database);
        jdbc = JdbcClient.create(dataSource);
        TransactionTemplate transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        ledger = new DispatchLedger(jdbc, transactions);
        outbox = new OutboxStore(jdbc, transactions);
        settle = new SettleStore(jdbc, transactions);
        recovery = new RecoveryStore(jdbc, transactions);
        effects = new EffectStore(jdbc, transactions, recovery);
        route = jdbc.sql("INSERT INTO route (environment, tenant_id, job_type, updated_by) VALUES ('e', 't', 'charge', 'x') RETURNING id").query(UUID.class).single();
        pool = jdbc.sql("INSERT INTO worker_pool (environment, tenant_id, job_type, kind, transport, destination, consumer_group) VALUES ('e', 't', 'charge', 'SELF_REGISTERED', 'redis', 'jobs', 'g') RETURNING id")
                .query(UUID.class).single();
    }

    JobRef newJob() {
        return new JobRef("e", JOB_KEYS.incrementAndGet());
    }

    OfferedJob offered(JobRef ref, String nativeToken) {
        return offered(ref, nativeToken, 3);
    }

    OfferedJob offered(JobRef ref, String nativeToken, int retries) {
        JobDetails details = new JobDetails(JobKind.BPMN_ELEMENT, null, 7, null, "order", 5, 1, "charge", 6, retries, 0, List.of(), null, "default", null, List.of());
        return new OfferedJob(ref, "t", "charge", nativeToken, Instant.now().plusSeconds(600), details, Map.of(), Map.of("amount", 150));
    }

    DispatchPlan plan(RerunPolicy policy) {
        LeasePolicy limits = new LeasePolicy(Duration.ofSeconds(60), Duration.ofMinutes(5), Duration.ofMinutes(5), Duration.ofMinutes(10), 3, policy);
        long version = jdbc.sql("SELECT route_version FROM route WHERE id = ?").param(route).query(Long.class).single();
        return new DispatchPlan(route, version, pool, "redis", "jobs", List.of(), limits, null, null);
    }

    Offer offer(JobRef ref, String nativeToken, RerunPolicy policy) {
        return ledger.offer(offered(ref, nativeToken), plan(policy));
    }

    /** Offers a job as Zeebe does after a failure. */
    Offer offerWithRetries(JobRef ref, String nativeToken, int retries) {
        return ledger.offer(offered(ref, nativeToken, retries), plan(RerunPolicy.HOLD));
    }

    /** Offers a new job and returns what its message tells a worker. */
    LeaseRef dispatched(JobRef ref, RerunPolicy policy, String worker) {
        return leaseOf(offer(ref, "native-1", policy).dispatchId(), worker);
    }

    LeaseRef claimed(JobRef ref, RerunPolicy policy, String worker) {
        LeaseRef lease = dispatched(ref, policy, worker);
        ledger.claim(lease);
        return lease;
    }

    JobEnvelope envelope(UUID dispatchId) {
        String json = jdbc.sql("SELECT envelope FROM dispatch_outbox WHERE dispatch_id = ?").param(dispatchId).query(String.class).single();
        return new EnvelopeCodec().decode(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    LeaseRef leaseOf(UUID dispatchId, String worker) {
        JobEnvelope envelope = envelope(dispatchId);
        return new LeaseRef(dispatchId, envelope.leaseToken(), envelope.fencingEpoch(), worker, UUID.randomUUID().toString());
    }

    DispatchState state(UUID dispatchId) {
        return ledger.stateOf(dispatchId).orElseThrow();
    }

    /** Makes a deadline of one run lie in the past. */
    void expire(UUID dispatchId, String column) {
        jdbc.sql(java.text.MessageFormat.format("UPDATE dispatch SET {0} = now() - interval ''1 second'' WHERE id = ?", column)).param(dispatchId).update();
    }

    /** Lets a silent worker run out of all its time. */
    void loseWorker(UUID dispatchId) {
        expire(dispatchId, "lease_expires_at");
        recovery.suspectSilent(1000);
        expire(dispatchId, "grace_deadline");
        recovery.giveUpSilent(1000);
    }

    /** Takes the due commands of one run, as a replica does that sends them now. */
    List<SettleTask> send(UUID dispatchId) {
        return settle.take(1000, Duration.ofMinutes(1), Set.of()).stream().filter(task -> task.dispatchId().equals(dispatchId)).toList();
    }

    /** Takes the due commands of one run and reports the given reaction of Zeebe. */
    List<SettleTask> settle(UUID dispatchId, SettleOutcome outcome) {
        List<SettleTask> tasks = settle.take(1000, Duration.ZERO, Set.of()).stream().filter(task -> task.dispatchId().equals(dispatchId)).toList();
        tasks.forEach(task -> settle.finish(task, outcome, "test", Duration.ZERO));
        return tasks;
    }

    List<String> commands(UUID dispatchId) {
        return jdbc.sql("SELECT kind || ':' || state FROM settle_command WHERE dispatch_id = ? ORDER BY created_at, kind").param(dispatchId).query(String.class).list();
    }

    static String json(Object value) {
        return JsonMapper.shared().writeValueAsString(value);
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
