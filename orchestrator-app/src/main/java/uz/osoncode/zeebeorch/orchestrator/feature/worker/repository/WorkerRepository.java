package uz.osoncode.zeebeorch.orchestrator.feature.worker.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uz.osoncode.zeebeorch.api.worker.RegisterRequest;
import uz.osoncode.zeebeorch.orchestrator.common.util.Json;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.entity.WorkerEntity;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.enums.DrainReason;
import uz.osoncode.zeebeorch.routing.conflict.Binding;
import uz.osoncode.zeebeorch.routing.conflict.Channel;
import uz.osoncode.zeebeorch.routing.enums.PoolKind;
import uz.osoncode.zeebeorch.routing.enums.WorkerState;
import uz.osoncode.zeebeorch.routing.model.RouteKey;

@Repository
@RequiredArgsConstructor
public class WorkerRepository {

    private final JdbcClient jdbc;
    private final Json json;

    public Optional<WorkerEntity> findForUpdate(String id) {
        return jdbc.sql("SELECT * FROM worker WHERE id = ? FOR UPDATE").param(id).query(this::worker).optional();
    }

    /** Reads a worker and keeps it from being evicted until the transaction ends. */
    public Optional<WorkerEntity> findForShare(String id) {
        return jdbc.sql("SELECT * FROM worker WHERE id = ? FOR SHARE").param(id).query(this::worker).optional();
    }

    public List<WorkerEntity> findAll() {
        return jdbc.sql("SELECT * FROM worker ORDER BY registered_at DESC").query(this::worker).list();
    }

    /** @return workers whose state may have to change because of time alone. */
    public List<String> findUnsettled() {
        return jdbc.sql("SELECT id FROM worker WHERE state IN ('REGISTERED', 'ACTIVE', 'DEGRADED', 'DRAINING') ORDER BY id").query(String.class).list();
    }

    public void save(RegisterRequest request, String owner, long ownerEpoch) {
        jdbc.sql("""
                INSERT INTO worker (id, owner_principal, owner_epoch, state, capabilities, metadata) VALUES (:id, :owner, :epoch, 'REGISTERED', :capabilities::jsonb, :metadata::jsonb)
                ON CONFLICT (id) DO UPDATE SET owner_principal = excluded.owner_principal, owner_epoch = excluded.owner_epoch, state = 'REGISTERED', capabilities = excluded.capabilities,
                    metadata = excluded.metadata, registered_at = now(), last_heartbeat_at = now(), state_changed_at = now(), drain_deadline = NULL, drain_reason = NULL""")
                .param("id", request.workerId()).param("owner", owner).param("epoch", ownerEpoch).param("capabilities", json.write(request.capabilities() == null ? List.of() : request.capabilities()))
                .param("metadata", json.write(request.metadata() == null ? Map.of() : request.metadata())).update();
    }

    public void replaceBindings(String workerId, Collection<UUID> pools) {
        jdbc.sql("DELETE FROM worker_binding WHERE worker_id = ?").param(workerId).update();
        pools.stream().distinct().forEach(pool -> jdbc.sql("INSERT INTO worker_binding (worker_id, pool_id) VALUES (?, ?)").params(workerId, pool).update());
    }

    public List<UUID> findPools(String workerId) {
        return jdbc.sql("SELECT pool_id FROM worker_binding WHERE worker_id = ? ORDER BY pool_id").param(workerId).query(UUID.class).list();
    }

    public void noteHeartbeat(String id, WorkerState state) {
        jdbc.sql("""
                UPDATE worker SET last_heartbeat_at = now(), state_changed_at = CASE WHEN state = :state THEN state_changed_at ELSE now() END, state = :state,
                    drain_deadline = CASE WHEN :state = 'DRAINING' THEN drain_deadline END, drain_reason = CASE WHEN :state = 'DRAINING' THEN drain_reason END WHERE id = :id""")
                .param("state", state.name()).param("id", id).update();
    }

    public void changeState(String id, WorkerState state) {
        jdbc.sql("UPDATE worker SET state = ?, state_changed_at = now() WHERE id = ?").params(state.name(), id).update();
    }

    public void startDrain(String id, DrainReason reason, Duration limit) {
        jdbc.sql("UPDATE worker SET state = 'DRAINING', state_changed_at = now(), drain_reason = ?, drain_deadline = now() + make_interval(secs => ?) WHERE id = ?")
                .params(reason.name(), limit.toSeconds(), id).update();
    }

    /** @return bindings of living workers: those of this worker, and those serving any of these job types. */
    public List<Binding> findBindings(String workerId, String environment, String tenantId, Collection<String> jobTypes) {
        return jdbc.sql("""
                SELECT w.id, w.owner_principal, w.owner_epoch, w.state, p.kind, p.environment, p.tenant_id, p.job_type, p.transport, p.destination, p.consumer_group, p.managed_version_id,
                       COALESCE(r.matcher_key, '') AS matcher_key
                FROM worker w JOIN worker_binding b ON b.worker_id = w.id JOIN worker_pool p ON p.id = b.pool_id
                     LEFT JOIN route_target t ON t.pool_id = p.id LEFT JOIN route r ON r.id = t.route_id
                WHERE w.state IN ('REGISTERED', 'ACTIVE', 'DEGRADED', 'DRAINING')
                  AND (w.id = :worker OR (p.environment = :environment AND p.tenant_id = :tenant AND p.job_type = ANY(:types)))""")
                .param("worker", workerId).param("environment", environment).param("tenant", tenantId).param("types", jobTypes.toArray(String[]::new))
                .query((row, n) -> new Binding(row.getString("id"), row.getString("owner_principal"), row.getLong("owner_epoch"), PoolKind.valueOf(row.getString("kind")),
                        new RouteKey(row.getString("environment"), row.getString("tenant_id"), row.getString("job_type")), row.getString("matcher_key"),
                        new Channel(row.getString("transport"), row.getString("destination"), row.getString("consumer_group")), row.getString("managed_version_id"),
                        WorkerState.valueOf(row.getString("state")))).list();
    }

    /** @return the epoch an id had last, so that it only ever rises. */
    public Optional<Long> lastOwnerEpoch(String id) {
        return jdbc.sql("SELECT owner_epoch FROM worker WHERE id = ?").param(id).query(Long.class).optional();
    }

    public Instant now() {
        return jdbc.sql("SELECT now()").query(Timestamp.class).single().toInstant();
    }

    /** Makes two registrations of the same id wait for each other. */
    public void lock(String id) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 1))").param(id).query((row, n) -> 1).single();
    }

    public int deleteFinished(Duration olderThan) {
        return jdbc.sql("""
                DELETE FROM worker w WHERE state IN ('DRAINED', 'EVICTED') AND state_changed_at < now() - make_interval(secs => ?)
                  AND NOT EXISTS (SELECT 1 FROM dispatch d WHERE d.holder_worker_id = w.id AND d.state IN ('CLAIMED', 'SUSPECT', 'HELD', 'SETTLING'))""").param(olderThan.toSeconds()).update();
    }

    private WorkerEntity worker(ResultSet row, int number) throws SQLException {
        Timestamp deadline = row.getTimestamp("drain_deadline");
        String reason = row.getString("drain_reason");
        return new WorkerEntity(row.getString("id"), row.getString("owner_principal"), row.getLong("owner_epoch"), WorkerState.valueOf(row.getString("state")),
                json.textList(row.getString("capabilities")), json.textMap(row.getString("metadata")), row.getTimestamp("registered_at").toInstant(), row.getTimestamp("last_heartbeat_at").toInstant(),
                deadline == null ? null : deadline.toInstant(), reason == null ? null : DrainReason.valueOf(reason));
    }
}
