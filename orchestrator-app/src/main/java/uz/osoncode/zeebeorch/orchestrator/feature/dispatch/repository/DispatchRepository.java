package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.text.MessageFormat;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uz.osoncode.zeebeorch.ledger.enums.DispatchState;
import uz.osoncode.zeebeorch.orchestrator.common.util.Json;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.dto.DispatchDetail;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.dto.DispatchQuery;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.dto.DispatchView;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.entity.CanaryRecord;

/** Reads runs for people, metrics and the canary guard. */
@Repository
@RequiredArgsConstructor
public class DispatchRepository {

    private static final String GRANTED = """
            EXISTS (SELECT 1 FROM jsonb_to_recordset(:grants::jsonb) AS g(environment text, "tenantId" text, "jobTypeLike" text)
                    WHERE (g.environment IS NULL OR g.environment = d.environment) AND (g."tenantId" IS NULL OR g."tenantId" = d.tenant_id) AND (g."jobTypeLike" IS NULL OR d.job_type LIKE g."jobTypeLike"))""";
    private static final String SUMMARY = """
            d.id, d.environment, d.tenant_id, d.job_type, d.job_key, d.job_kind, d.process_instance_key, d.bpmn_process_id, d.element_id, d.pool_id, d.attempt, d.state, d.holder_worker_id, d.hold_reason,
            d.cancel_requested, d.traceparent, d.created_at, d.claimed_at, d.finished_at""";

    private final JdbcClient jdbc;
    private final Json json;

    /** One permission in the form the query needs. */
    public record GrantFilter(String environment, String tenantId, String jobTypeLike) {
    }

    /** One number for the metrics. */
    public record Count(String environment, String tenantId, String jobType, String state, long value) {
    }

    public List<DispatchView> find(List<GrantFilter> grants, DispatchQuery query) {
        return bind(jdbc.sql(MessageFormat.format("SELECT {0} FROM dispatch d WHERE {1} AND {2} ORDER BY d.created_at DESC, d.id LIMIT :size OFFSET :offset", SUMMARY, GRANTED, FILTER)), grants, query)
                .param("size", query.pageSize()).param("offset", (long) query.pageNumber() * query.pageSize()).query(DispatchRepository::view).list();
    }

    public long count(List<GrantFilter> grants, DispatchQuery query) {
        return bind(jdbc.sql(MessageFormat.format("SELECT count(*) FROM dispatch d WHERE {0} AND {1}", GRANTED, FILTER)), grants, query).query(Long.class).single();
    }

    private static final String FILTER = """
            (CAST(:state AS text) IS NULL OR d.state = :state) AND (CAST(:environment AS text) IS NULL OR d.environment = :environment) AND (CAST(:tenant AS text) IS NULL OR d.tenant_id = :tenant)
            AND (CAST(:jobType AS text) IS NULL OR d.job_type = :jobType) AND (CAST(:jobKey AS bigint) IS NULL OR d.job_key = :jobKey)
            AND (CAST(:instance AS bigint) IS NULL OR d.process_instance_key = :instance) AND (CAST(:worker AS text) IS NULL OR d.holder_worker_id = :worker)""";

    private JdbcClient.StatementSpec bind(JdbcClient.StatementSpec sql, List<GrantFilter> grants, DispatchQuery query) {
        return sql.param("grants", json.write(grants)).param("state", query.state() == null ? null : query.state().name()).param("environment", query.environment()).param("tenant", query.tenantId())
                .param("jobType", query.jobType()).param("jobKey", query.jobKey()).param("instance", query.processInstanceKey()).param("worker", query.workerId());
    }

    public Optional<DispatchView> findById(UUID id) {
        return jdbc.sql(MessageFormat.format("SELECT {0} FROM dispatch d WHERE d.id = ?", SUMMARY)).param(id).query(DispatchRepository::view).optional();
    }

    public List<DispatchView> findRuns(String environment, long jobKey) {
        return jdbc.sql(MessageFormat.format("SELECT {0} FROM dispatch d WHERE d.environment = ? AND d.job_key = ? ORDER BY d.fencing_epoch DESC", SUMMARY)).params(environment, jobKey)
                .query(DispatchRepository::view).list();
    }

    /** @return the answers of a run. They may hold personal data. */
    public DispatchDetail.Answers findAnswers(UUID id) {
        return jdbc.sql("SELECT result_type, result_payload, late_result, decided_by FROM dispatch WHERE id = ?").param(id)
                .query((row, n) -> new DispatchDetail.Answers(row.getString(1), json.map(row.getString(2)), json.map(row.getString(3)), row.getString(4))).single();
    }

    public List<DispatchDetail.Step> findSteps(String environment, long jobKey) {
        return jdbc.sql("SELECT name, state, started_at, done_at FROM effect_journal WHERE environment = ? AND job_key = ? ORDER BY started_at").params(environment, jobKey)
                .query((row, n) -> new DispatchDetail.Step(row.getString(1), row.getString(2), row.getTimestamp(3).toInstant(), instant(row, "done_at"))).list();
    }

    public List<DispatchDetail.Command> findCommands(UUID id) {
        return jdbc.sql("SELECT kind, state, attempts, last_error, created_at FROM settle_command WHERE dispatch_id = ? ORDER BY created_at").param(id)
                .query((row, n) -> new DispatchDetail.Command(row.getString(1), row.getString(2), row.getInt(3), row.getString(4), row.getTimestamp(5).toInstant())).list();
    }

    public CanaryRecord recordOf(UUID poolId, Instant since, Duration window) {
        return jdbc.sql("""
                SELECT count(*) AS total, count(*) FILTER (WHERE result_type = 'BPMN_ERROR') AS errors, count(*) FILTER (WHERE result_type = 'FAIL') AS fails,
                       count(*) FILTER (WHERE state = 'EXPIRED' OR hold_reason IS NOT NULL) AS lost
                FROM dispatch WHERE pool_id = :pool AND created_at >= :since AND updated_at >= now() - make_interval(secs => :window)
                  AND state NOT IN ('PENDING', 'PUBLISHED', 'CLAIMED', 'SUSPECT', 'CANCELLED')""")
                .param("pool", poolId).param("since", Timestamp.from(since)).param("window", window.toSeconds())
                .query((row, n) -> new CanaryRecord(row.getLong(1), row.getLong(2), row.getLong(3), row.getLong(4))).single();
    }

    public List<Count> countUnfinished() {
        return jdbc.sql("""
                SELECT environment, tenant_id, job_type, state, count(*) FROM dispatch WHERE state IN ('PENDING', 'PUBLISHED', 'CLAIMED', 'SUSPECT', 'HELD', 'SETTLING') GROUP BY 1, 2, 3, 4""")
                .query((row, n) -> new Count(row.getString(1), row.getString(2), row.getString(3), row.getString(4), row.getLong(5))).list();
    }

    public List<Count> countLongRunning() {
        return jdbc.sql("""
                SELECT d.environment, d.tenant_id, d.job_type, 'LONG', count(*) FROM dispatch d JOIN route r ON r.id = d.route_id
                WHERE d.state IN ('CLAIMED', 'SUSPECT') AND d.claimed_at < now() - make_interval(secs => r.long_running_seconds) GROUP BY 1, 2, 3""")
                .query((row, n) -> new Count(row.getString(1), row.getString(2), row.getString(3), row.getString(4), row.getLong(5))).list();
    }

    public Map<String, Long> countWorkers() {
        return jdbc.sql("SELECT state, count(*) FROM worker GROUP BY state").query((row, n) -> Map.entry(row.getString(1), row.getLong(2))).list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public double oldestOutboxSeconds() {
        return jdbc.sql("SELECT COALESCE(EXTRACT(EPOCH FROM now() - min(created_at)), 0) FROM dispatch_outbox").query(Double.class).single();
    }

    public double oldestCommandSeconds() {
        return jdbc.sql("SELECT COALESCE(EXTRACT(EPOCH FROM now() - min(created_at)), 0) FROM settle_command WHERE state IN ('PENDING', 'SENDING', 'OFFERED_AGAIN')").query(Double.class).single();
    }

    /** Deletes finished runs. Fences go with them, but only for jobs that have no run left. */
    public int deleteFinished(Duration olderThan, int limit) {
        int runs = jdbc.sql("""
                DELETE FROM dispatch WHERE id IN (SELECT id FROM dispatch WHERE finished_at < now() - make_interval(secs => ?)
                    AND state NOT IN ('PENDING', 'PUBLISHED', 'CLAIMED', 'SUSPECT', 'HELD', 'SETTLING') LIMIT ? FOR UPDATE SKIP LOCKED)""").params(olderThan.toSeconds(), limit).update();
        int fences = jdbc.sql("""
                DELETE FROM job_fence WHERE (environment, job_key) IN (SELECT f.environment, f.job_key FROM job_fence f WHERE f.updated_at < now() - make_interval(secs => ?)
                    AND NOT EXISTS (SELECT 1 FROM dispatch d WHERE d.environment = f.environment AND d.job_key = f.job_key) LIMIT ? FOR UPDATE SKIP LOCKED)""").params(olderThan.toSeconds(), limit).update();
        return runs + fences;
    }

    public int deleteEffects(Duration olderThan) {
        return jdbc.sql("""
                DELETE FROM effect_journal e WHERE started_at < now() - make_interval(secs => ?)
                  AND NOT EXISTS (SELECT 1 FROM dispatch d WHERE d.environment = e.environment AND d.job_key = e.job_key)""").param(olderThan.toSeconds()).update();
    }

    private static DispatchView view(ResultSet row, int number) throws SQLException {
        return new DispatchView(row.getObject("id", UUID.class), row.getString("environment"), row.getString("tenant_id"), row.getString("job_type"), String.valueOf(row.getLong("job_key")),
                row.getString("job_kind"), String.valueOf(row.getLong("process_instance_key")), row.getString("bpmn_process_id"), row.getString("element_id"), row.getObject("pool_id", UUID.class),
                row.getInt("attempt"), DispatchState.valueOf(row.getString("state")), row.getString("holder_worker_id"), row.getString("hold_reason"), row.getBoolean("cancel_requested"),
                traceId(row.getString("traceparent")), instant(row, "created_at"), instant(row, "claimed_at"), instant(row, "finished_at"));
    }

    private static String traceId(String traceparent) {
        return traceparent == null ? null : traceparent.split("-")[1];
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
