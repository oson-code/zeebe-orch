package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.service;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;
import uz.osoncode.zeebeorch.api.runtime.Assignment;
import uz.osoncode.zeebeorch.api.runtime.BuildResult;
import uz.osoncode.zeebeorch.api.runtime.BuildTask;
import uz.osoncode.zeebeorch.api.runtime.ClaimBuildRequest;
import uz.osoncode.zeebeorch.api.runtime.Program;
import uz.osoncode.zeebeorch.api.runtime.RegisterRuntimeRequest;
import uz.osoncode.zeebeorch.api.worker.RegisterResponse;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.audit.api.AuditApi;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.api.CamundaActor;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.api.ManagedWorkerApi;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.entity.ManagedVersion;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.mapper.ManagedWorkerMapper;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.repository.ManagedWorkerRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteApi;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.api.SecretApi;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.api.WorkerApi;

/** Serves the processes that run or compile managed workers. They hold no access to Camunda or the database. */
@Service
@RequiredArgsConstructor
public class RuntimeService implements ManagedWorkerApi {

    public static final String CONSUMER_GROUP = "zeebe-orch-runtimes";

    private static final Duration BUILD_LIMIT = Duration.ofMinutes(10);

    private final ManagedWorkerRepository workers;
    private final ManagedWorkerMapper mapper;
    private final RouteApi routes;
    private final WorkerApi registrations;
    private final SecretApi secrets;
    private final AuditApi audit;

    /** @return the versions of a language to run now. */
    public List<Assignment> assignments(Caller caller, WorkerLanguage language) {
        caller.requireAnywhere(Role.RUNTIME);
        return routes.current().pools().values().stream().filter(pool -> pool.managedVersionId() != null && pool.desiredState() != DesiredState.STOPPED)
                .filter(pool -> caller.may(Role.RUNTIME, pool.key().environment(), pool.key().tenantId(), pool.key().jobType()))
                .flatMap(pool -> workers.findVersion(pool.managedVersionId()).filter(version -> version.language() == language && version.ready()).map(version -> mapper.toAssignment(version, pool)).stream())
                .toList();
    }

    @Transactional
    public Program program(Caller caller, UUID versionId) {
        find(caller, versionId);
        Map<String, String> values = new TreeMap<>();
        workers.findSecrets(versionId).forEach((alias, secret) -> values.put(alias, secrets.reveal(secret)));
        if (!values.isEmpty()) {
            audit.record(caller, "SECRETS_HANDED_OUT", "MANAGED_WORKER_VERSION", versionId.toString(), Map.of("aliases", values.keySet()));
        }
        byte[] artifact = workers.findArtifact(versionId).orElseThrow(() -> OrchestratorException.conflict("the version is not built yet"));
        return new Program(versionId, artifact, sha256(artifact), values);
    }

    public RegisterResponse register(Caller caller, UUID versionId, RegisterRuntimeRequest request) {
        ManagedVersion version = find(caller, versionId);
        String destination = registrations.channelName(version.key(), MessageFormat.format("version {0}", versionId));
        return registrations.registerManaged(caller, request.workerId(), mapper.toPoolRequest(version, destination), request.metadata());
    }

    public Optional<BuildTask> claimBuild(Caller caller, ClaimBuildRequest request) {
        caller.requireAnywhere(Role.RUNTIME);
        return workers.claimBuild(request, BUILD_LIMIT).flatMap(workers::findVersion).map(mapper::toBuildTask);
    }

    public void finishBuild(Caller caller, UUID versionId, BuildResult result) {
        find(caller, versionId);
        if (!workers.finishBuild(versionId, result, result.artifact() == null ? null : sha256(result.artifact()))) {
            throw OrchestratorException.conflict("another builder took over this build");
        }
    }

    @Override
    public CamundaActor requireCamundaCall(Caller caller, UUID versionId, String method, String path) {
        ManagedVersion version = find(caller, versionId);
        if (version.camundaPermissions().stream().map(CamundaPermission::parse).noneMatch(permission -> permission.allows(method, path))) {
            throw new OrchestratorException(ErrorCode.DENY_GRANT, MessageFormat.format("this worker version may not call {0} {1}", method, path));
        }
        return mapper.toActor(version);
    }

    private ManagedVersion find(Caller caller, UUID versionId) {
        ManagedVersion version = workers.findVersion(versionId).orElseThrow(() -> OrchestratorException.notFound("version"));
        caller.require(Role.RUNTIME, version.key().environment(), version.key().tenantId(), version.key().jobType());
        return version;
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every Java runtime has SHA-256", e);
        }
    }
}
