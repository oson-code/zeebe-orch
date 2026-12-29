package uz.osoncode.zeebeorch.orchestrator.feature.route.repository;

import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.Guardrail;

@Repository
@RequiredArgsConstructor
public class GuardrailRepository {

    private final JdbcClient jdbc;

    public Map<UUID, Guardrail> findAll() {
        record Row(UUID route, Guardrail guardrail) {
        }
        return jdbc.sql("SELECT * FROM canary_guardrail").query((row, n) -> new Row(row.getObject("route_id", UUID.class), new Guardrail(row.getBoolean("enabled"), row.getInt("window_seconds"),
                row.getInt("min_samples"), row.getInt("max_error_bp"), row.getInt("max_fail_bp"), row.getInt("max_lease_timeout_bp"), row.getLong("max_broker_lag")))).list().stream()
                .collect(Collectors.toMap(Row::route, Row::guardrail));
    }

    public void save(UUID routeId, Guardrail guardrail) {
        jdbc.sql("""
                INSERT INTO canary_guardrail (route_id, enabled, window_seconds, min_samples, max_error_bp, max_fail_bp, max_lease_timeout_bp, max_broker_lag) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (route_id) DO UPDATE SET enabled = excluded.enabled, window_seconds = excluded.window_seconds, min_samples = excluded.min_samples, max_error_bp = excluded.max_error_bp,
                    max_fail_bp = excluded.max_fail_bp, max_lease_timeout_bp = excluded.max_lease_timeout_bp, max_broker_lag = excluded.max_broker_lag""")
                .params(routeId, guardrail.enabled(), guardrail.windowSeconds(), guardrail.minSamples(), guardrail.maxErrorBp(), guardrail.maxFailBp(), guardrail.maxLeaseTimeoutBp(), guardrail.maxBrokerLag()).update();
    }
}
