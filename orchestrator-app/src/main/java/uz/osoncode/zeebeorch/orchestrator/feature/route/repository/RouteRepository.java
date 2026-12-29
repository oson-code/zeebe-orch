package uz.osoncode.zeebeorch.orchestrator.feature.route.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uz.osoncode.zeebeorch.ledger.enums.RerunPolicy;
import uz.osoncode.zeebeorch.orchestrator.common.util.Json;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteSettings;
import uz.osoncode.zeebeorch.orchestrator.feature.route.entity.RouteEntity;
import uz.osoncode.zeebeorch.routing.enums.TargetRole;
import uz.osoncode.zeebeorch.routing.model.Route;
import uz.osoncode.zeebeorch.routing.model.RouteKey;
import uz.osoncode.zeebeorch.routing.model.RouteTarget;

@Repository
@RequiredArgsConstructor
public class RouteRepository {

    private final JdbcClient jdbc;
    private final Json json;

    public List<RouteEntity> findAll() {
        return jdbc.sql("SELECT * FROM route ORDER BY environment, tenant_id, job_type, matcher_key").query(this::route).list();
    }

    public Optional<RouteEntity> findById(UUID id) {
        return jdbc.sql("SELECT * FROM route WHERE id = ? FOR UPDATE").param(id).query(this::route).optional();
    }

    public Optional<RouteEntity> findByKey(RouteKey key, String matcherKey) {
        return jdbc.sql("SELECT * FROM route WHERE environment = ? AND tenant_id = ? AND job_type = ? AND matcher_key = ?").params(key.environment(), key.tenantId(), key.jobType(), matcherKey)
                .query(this::route).optional();
    }

    public Map<UUID, List<RouteTarget>> findTargets() {
        record Row(UUID route, RouteTarget target) {
        }
        return jdbc.sql("SELECT route_id, pool_id, role, weight_bp FROM route_target ORDER BY id")
                .query((row, n) -> new Row(row.getObject(1, UUID.class), new RouteTarget(row.getObject(2, UUID.class), TargetRole.valueOf(row.getString(3)), row.getInt(4)))).list().stream()
                .collect(Collectors.groupingBy(Row::route, Collectors.mapping(Row::target, Collectors.toList())));
    }

    public UUID insert(RouteKey key, Map<String, String> matchers, RouteSettings settings, String by) {
        return bind(jdbc.sql("""
                INSERT INTO route (environment, tenant_id, job_type, header_matchers, matcher_key, allow_fallback, rerun_policy, fetch_variables, required_capabilities, lease_ttl_seconds,
                    reconnect_grace_seconds, claim_timeout_seconds, zeebe_timeout_seconds, max_dispatch_attempts, long_running_seconds, stream_enabled, updated_by)
                VALUES (:environment, :tenant, :jobType, :matchers::jsonb, :matcherKey, :fallback, :rerun, :variables::jsonb, :capabilities::jsonb, :ttl, :grace, :claim, :zeebe, :attempts, :long, :stream, :by)
                RETURNING id"""), settings, by)
                .param("environment", key.environment()).param("tenant", key.tenantId()).param("jobType", key.jobType()).param("matchers", json.write(matchers)).param("matcherKey", Route.matcherKey(matchers))
                .query(UUID.class).single();
    }

    public void update(UUID id, RouteSettings settings, String by) {
        bind(jdbc.sql("""
                UPDATE route SET allow_fallback = :fallback, rerun_policy = :rerun, fetch_variables = :variables::jsonb, required_capabilities = :capabilities::jsonb, lease_ttl_seconds = :ttl,
                    reconnect_grace_seconds = :grace, claim_timeout_seconds = :claim, zeebe_timeout_seconds = :zeebe, max_dispatch_attempts = :attempts, long_running_seconds = :long,
                    stream_enabled = :stream, updated_by = :by, updated_at = now(), route_version = route_version + 1 WHERE id = :id"""), settings, by).param("id", id).update();
    }

    public void replaceTargets(UUID routeId, List<RouteTarget> targets, String by) {
        jdbc.sql("DELETE FROM route_target WHERE route_id = ?").param(routeId).update();
        targets.forEach(target -> jdbc.sql("INSERT INTO route_target (route_id, pool_id, role, weight_bp) VALUES (?, ?, ?, ?)")
                .params(routeId, target.poolId(), target.role().name(), target.weightBp()).update());
        jdbc.sql("UPDATE route SET route_version = route_version + 1, updated_by = ?, updated_at = now() WHERE id = ?").params(by, routeId).update();
    }

    public boolean delete(UUID id) {
        return jdbc.sql("DELETE FROM route WHERE id = ?").param(id).update() == 1;
    }

    /** In id order, so two changes that touch the same routes cannot block each other for ever. */
    public void raiseVersionsOfPool(UUID poolId) {
        jdbc.sql("""
                UPDATE route SET route_version = route_version + 1
                WHERE id IN (SELECT r.id FROM route r JOIN route_target t ON t.route_id = r.id WHERE t.pool_id = ? ORDER BY r.id FOR UPDATE OF r)""").param(poolId).update();
    }

    public void lock(RouteKey key) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))").param(json.write(key)).query((row, n) -> 1).single();
    }

    private static JdbcClient.StatementSpec bind(JdbcClient.StatementSpec sql, RouteSettings settings, String by, Json json) {
        return sql.param("fallback", settings.allowFallback()).param("rerun", settings.rerunPolicy().name()).param("variables", json.write(settings.fetchVariables()))
                .param("capabilities", json.write(settings.requiredCapabilities())).param("ttl", settings.leaseTtlSeconds()).param("grace", settings.reconnectGraceSeconds())
                .param("claim", settings.claimTimeoutSeconds()).param("zeebe", settings.zeebeTimeoutSeconds()).param("attempts", settings.maxDispatchAttempts())
                .param("long", settings.longRunningSeconds()).param("stream", settings.streamEnabled()).param("by", by);
    }

    private JdbcClient.StatementSpec bind(JdbcClient.StatementSpec sql, RouteSettings settings, String by) {
        return bind(sql, settings, by, json);
    }

    private RouteEntity route(ResultSet row, int number) throws SQLException {
        RouteSettings settings = new RouteSettings(row.getBoolean("allow_fallback"), RerunPolicy.valueOf(row.getString("rerun_policy")), json.textList(row.getString("fetch_variables")),
                json.textList(row.getString("required_capabilities")), row.getInt("lease_ttl_seconds"), row.getInt("reconnect_grace_seconds"), row.getInt("claim_timeout_seconds"),
                row.getInt("zeebe_timeout_seconds"), row.getInt("max_dispatch_attempts"), row.getInt("long_running_seconds"), row.getBoolean("stream_enabled"));
        return new RouteEntity(row.getObject("id", UUID.class), new RouteKey(row.getString("environment"), row.getString("tenant_id"), row.getString("job_type")),
                json.textMap(row.getString("header_matchers")), settings, row.getLong("route_version"), row.getString("updated_by"), row.getTimestamp("updated_at").toInstant());
    }
}
