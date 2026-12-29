package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;
import uz.osoncode.zeebeorch.api.runtime.BuildResult;
import uz.osoncode.zeebeorch.api.runtime.ClaimBuildRequest;
import uz.osoncode.zeebeorch.api.runtime.VersionLimits;
import uz.osoncode.zeebeorch.orchestrator.common.util.Json;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto.CreateManagedWorkerRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto.CreateVersionRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto.ManagedWorkerView;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.entity.ManagedVersion;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.enums.BuildStatus;
import uz.osoncode.zeebeorch.routing.model.RouteKey;

@Repository
@RequiredArgsConstructor
public class ManagedWorkerRepository {

    private static final String VERSIONS = """
            SELECT v.*, w.name AS worker_name, w.environment, w.tenant_id, w.job_type, w.language, b.status AS build_status, b.log AS build_log
            FROM managed_worker_version v JOIN managed_worker w ON w.id = v.managed_worker_id LEFT JOIN managed_worker_build b ON b.version_id = v.id""";

    private static final TypeReference<Map<String, String>> LIBRARIES = new TypeReference<>() { };

    private final JdbcClient jdbc;
    private final Json json;
    private final JsonMapper mapper;

    public List<ManagedWorkerView> findAll() {
        return jdbc.sql("SELECT w.*, COALESCE((SELECT max(version_number) FROM managed_worker_version v WHERE v.managed_worker_id = w.id), 0) AS latest FROM managed_worker w ORDER BY w.name")
                .query(ManagedWorkerRepository::worker).list();
    }

    public Optional<ManagedWorkerView> findById(UUID id) {
        return jdbc.sql("SELECT w.*, COALESCE((SELECT max(version_number) FROM managed_worker_version v WHERE v.managed_worker_id = w.id), 0) AS latest FROM managed_worker w WHERE w.id = ?").param(id)
                .query(ManagedWorkerRepository::worker).optional();
    }

    public UUID insert(CreateManagedWorkerRequest request, String by) {
        return jdbc.sql("INSERT INTO managed_worker (name, environment, tenant_id, job_type, language, description, created_by) VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id")
                .params(request.name(), request.environment(), request.tenantId(), request.jobType(), request.language().name(), request.description(), by).query(UUID.class).single();
    }

    public UUID insertVersion(UUID workerId, CreateVersionRequest request, String transport, VersionLimits limits, String sha256, String by) {
        // the lock makes version numbers gapless
        jdbc.sql("SELECT id FROM managed_worker WHERE id = ? FOR UPDATE").param(workerId).query(UUID.class).single();
        UUID id = jdbc.sql("""
                INSERT INTO managed_worker_version (managed_worker_id, version_number, source_code, source_sha256, transport, libraries, limits, egress_allowlist, camunda_permissions, created_by)
                VALUES (:worker, (SELECT COALESCE(max(version_number), 0) + 1 FROM managed_worker_version WHERE managed_worker_id = :worker), :source, :sha, :transport, :libraries::jsonb, :limits::jsonb, :egress::jsonb, :permissions::jsonb, :by)
                RETURNING id""")
                .param("worker", workerId).param("source", request.sourceCode()).param("sha", sha256).param("transport", transport).param("libraries", json.write(request.libraries() == null ? Map.of() : request.libraries())).param("limits", json.write(limits))
                .param("egress", json.write(request.egressAllowlist() == null ? List.of() : request.egressAllowlist()))
                .param("permissions", json.write(request.camundaPermissions() == null ? List.of() : request.camundaPermissions())).param("by", by).query(UUID.class).single();
        if (request.secrets() != null) {
            request.secrets().forEach((alias, secret) -> jdbc.sql("INSERT INTO managed_worker_secret (version_id, alias, secret_id) VALUES (?, ?, ?)").params(id, alias, secret).update());
        }
        return id;
    }

    public List<ManagedVersion> findVersions(UUID workerId) {
        return jdbc.sql(MessageFormat.format("{0} WHERE v.managed_worker_id = ? ORDER BY v.version_number DESC", VERSIONS)).param(workerId).query(this::version).list();
    }

    public Optional<ManagedVersion> findVersion(UUID versionId) {
        return jdbc.sql(MessageFormat.format("{0} WHERE v.id = ?", VERSIONS)).param(versionId).query(this::version).optional();
    }

    public Map<String, UUID> findSecrets(UUID versionId) {
        return jdbc.sql("SELECT alias, secret_id FROM managed_worker_secret WHERE version_id = ? ORDER BY alias").param(versionId)
                .query((row, n) -> Map.entry(row.getString(1), row.getObject(2, UUID.class))).list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public void requestBuild(UUID versionId) {
        jdbc.sql("INSERT INTO managed_worker_build (version_id, status) VALUES (?, 'PENDING')").param(versionId).update();
    }

    /** Puts a failed build back in the queue. */
    public boolean repeatBuild(UUID versionId) {
        return jdbc.sql("UPDATE managed_worker_build SET status = 'PENDING', builder_id = NULL, log = NULL, finished_at = NULL WHERE version_id = ? AND status = 'FAILED'").param(versionId).update() == 1;
    }

    /** Takes a waiting build, or one whose builder seems to have died. */
    public Optional<UUID> claimBuild(ClaimBuildRequest request, Duration giveUpAfter) {
        return jdbc.sql("""
                UPDATE managed_worker_build SET status = 'BUILDING', builder_id = ?, started_at = now()
                WHERE version_id = (SELECT b.version_id FROM managed_worker_build b JOIN managed_worker_version v ON v.id = b.version_id JOIN managed_worker w ON w.id = v.managed_worker_id
                                    WHERE w.language = ? AND (b.status = 'PENDING' OR (b.status = 'BUILDING' AND b.started_at < now() - make_interval(secs => ?)))
                                    ORDER BY v.created_at LIMIT 1 FOR UPDATE OF b SKIP LOCKED) RETURNING version_id""").params(request.builderId(), request.language().name(), giveUpAfter.toSeconds()).query(UUID.class).optional();
    }

    public boolean finishBuild(UUID versionId, BuildResult result, String sha256) {
        return jdbc.sql("UPDATE managed_worker_build SET status = ?, artifact = ?, artifact_sha256 = ?, log = ?, finished_at = now() WHERE version_id = ? AND status = 'BUILDING' AND builder_id = ?")
                .params(result.artifact() == null ? BuildStatus.FAILED.name() : BuildStatus.READY.name(), result.artifact(), sha256, result.log(), versionId, result.builderId()).update() == 1;
    }

    public Optional<byte[]> findArtifact(UUID versionId) {
        return jdbc.sql("SELECT artifact FROM managed_worker_build WHERE version_id = ? AND status = 'READY'").param(versionId).query((row, n) -> row.getBytes(1)).optional();
    }

    private static ManagedWorkerView worker(ResultSet row, int number) throws SQLException {
        return new ManagedWorkerView(row.getObject("id", UUID.class), row.getString("name"), row.getString("environment"), row.getString("tenant_id"), row.getString("job_type"),
                WorkerLanguage.valueOf(row.getString("language")), row.getString("description"), row.getString("created_by"), row.getTimestamp("created_at").toInstant(), row.getInt("latest"));
    }

    private ManagedVersion version(ResultSet row, int number) throws SQLException {
        String build = row.getString("build_status");
        return new ManagedVersion(row.getObject("id", UUID.class), row.getObject("managed_worker_id", UUID.class), row.getString("worker_name"),
                new RouteKey(row.getString("environment"), row.getString("tenant_id"), row.getString("job_type")), WorkerLanguage.valueOf(row.getString("language")), row.getInt("version_number"),
                row.getString("source_code"), row.getString("source_sha256"), row.getString("transport"), mapper.readValue(row.getString("libraries"), LIBRARIES), mapper.readValue(row.getString("limits"), VersionLimits.class), json.textList(row.getString("egress_allowlist")),
                json.textList(row.getString("camunda_permissions")), build == null ? null : BuildStatus.valueOf(build), row.getString("build_log"), row.getString("created_by"),
                row.getTimestamp("created_at").toInstant());
    }
}
