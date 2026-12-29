package uz.osoncode.zeebeorch.orchestrator.feature.route.repository;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.MessageFormat;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolState;
import uz.osoncode.zeebeorch.routing.enums.PoolKind;
import uz.osoncode.zeebeorch.routing.model.RouteKey;

@Repository
@RequiredArgsConstructor
public class PoolRepository {

    private final JdbcClient jdbc;

    public List<PoolState> findAll() {
        return jdbc.sql("""
                SELECT p.*, v.version_number, (SELECT array_agg(w.id ORDER BY w.id) FROM worker_binding b JOIN worker w ON w.id = b.worker_id
                             WHERE b.pool_id = p.id AND w.state IN ('REGISTERED', 'ACTIVE', 'DEGRADED')) AS workers
                FROM worker_pool p LEFT JOIN managed_worker_version v ON v.id = p.managed_version_id ORDER BY p.created_at""")
                .query(PoolRepository::pool).list();
    }

    public UUID ensure(PoolRequest request) {
        RouteKey key = request.key();
        jdbc.sql("""
                INSERT INTO worker_pool (environment, tenant_id, job_type, kind, managed_version_id, transport, destination, consumer_group) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT ON CONSTRAINT ux_worker_pool_channel DO NOTHING""")
                .params(key.environment(), key.tenantId(), key.jobType(), request.kind().name(), request.managedVersionId(), request.transport(), request.destination(), request.consumerGroup()).update();
        return jdbc.sql("""
                SELECT id FROM worker_pool WHERE environment = ? AND tenant_id = ? AND job_type = ? AND transport = ? AND destination = ? AND consumer_group = ?
                  AND kind = ? AND managed_version_id IS NOT DISTINCT FROM ?""")
                .params(key.environment(), key.tenantId(), key.jobType(), request.transport(), request.destination(), request.consumerGroup(), request.kind().name(), request.managedVersionId())
                .query(UUID.class).optional()
                .orElseThrow(() -> new OrchestratorException(ErrorCode.ROUTE_CONFLICT, MessageFormat.format("channel {0} already belongs to another kind of pool", request.destination())));
    }

    /** @return whether another tenant or environment consumes from this channel. Sharing it would hand them our jobs. */
    public boolean usedByOthers(PoolRequest request) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM worker_pool WHERE transport = ? AND destination = ? AND (environment <> ? OR tenant_id <> ?))")
                .params(request.transport(), request.destination(), request.key().environment(), request.key().tenantId()).query(Boolean.class).single();
    }

    public boolean setDesiredState(UUID id, DesiredState state) {
        return jdbc.sql("UPDATE worker_pool SET desired_state = ? WHERE id = ?").params(state.name(), id).update() == 1;
    }

    private static PoolState pool(ResultSet row, int number) throws SQLException {
        Array workers = row.getArray("workers");
        return new PoolState(row.getObject("id", UUID.class), new RouteKey(row.getString("environment"), row.getString("tenant_id"), row.getString("job_type")),
                PoolKind.valueOf(row.getString("kind")), row.getObject("managed_version_id", UUID.class), row.getObject("version_number", Integer.class), row.getString("transport"), row.getString("destination"), row.getString("consumer_group"),
                DesiredState.valueOf(row.getString("desired_state")), workers == null ? List.of() : List.of((String[]) workers.getArray()));
    }
}
