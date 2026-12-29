package uz.osoncode.zeebeorch.orchestrator.feature.route.repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.CreateOverrideRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.OverrideView;

@Repository
@RequiredArgsConstructor
public class OverrideRepository {

    private final JdbcClient jdbc;

    public List<OverrideView> findLive() {
        return jdbc.sql("SELECT * FROM route_override WHERE expires_at > now() ORDER BY created_at DESC")
                .query((row, n) -> new OverrideView(row.getObject("id", UUID.class), row.getString("environment"), row.getString("tenant_id"), row.getString("job_type"),
                        row.getObject("process_instance_key") == null ? null : String.valueOf(row.getLong("process_instance_key")), row.getObject("pool_id", UUID.class), row.getBoolean("strict"),
                        row.getString("reason"), row.getTimestamp("expires_at").toInstant(), row.getString("created_by"))).list();
    }

    public UUID insert(CreateOverrideRequest request, String by) {
        return jdbc.sql("""
                INSERT INTO route_override (environment, tenant_id, job_type, process_instance_key, pool_id, strict, reason, expires_at, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id""")
                .params(request.environment(), request.tenantId(), request.jobType(), request.processInstanceKey() == null ? null : Long.valueOf(request.processInstanceKey()), request.poolId(),
                        request.strict(), request.reason(), Timestamp.from(request.expiresAt()), by).query(UUID.class).single();
    }

    public boolean delete(UUID id) {
        return jdbc.sql("DELETE FROM route_override WHERE id = ?").param(id).update() == 1;
    }
}
