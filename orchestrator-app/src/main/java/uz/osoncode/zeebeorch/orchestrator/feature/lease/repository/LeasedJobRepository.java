package uz.osoncode.zeebeorch.orchestrator.feature.lease.repository;

import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uz.osoncode.zeebeorch.orchestrator.feature.lease.entity.LeasedJob;
import uz.osoncode.zeebeorch.transport.envelope.JobKind;

@Repository
@RequiredArgsConstructor
public class LeasedJobRepository {

    private final JdbcClient jdbc;

    public Optional<LeasedJob> find(UUID dispatchId) {
        return jdbc.sql("SELECT environment, tenant_id, job_type, job_key, job_kind, listener_event, native_lease_token, traceparent FROM dispatch WHERE id = ?").param(dispatchId)
                .query((row, n) -> new LeasedJob(row.getString(1), row.getString(2), row.getString(3), row.getLong(4), JobKind.valueOf(row.getString(5)), row.getString(6), row.getString(7), row.getString(8)))
                .optional();
    }
}
