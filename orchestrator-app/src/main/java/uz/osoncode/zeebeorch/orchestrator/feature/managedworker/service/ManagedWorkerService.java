package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.service;

import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.osoncode.zeebeorch.api.runtime.VersionLimits;
import uz.osoncode.zeebeorch.ledger.store.LeaseTokens;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.audit.api.AuditApi;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto.CreateManagedWorkerRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto.CreateVersionRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto.DeployRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto.ManagedWorkerView;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto.VersionView;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.entity.ManagedVersion;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.mapper.ManagedWorkerMapper;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.repository.ManagedWorkerRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolState;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteApi;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.api.SecretApi;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.api.WorkerApi;
import uz.osoncode.zeebeorch.orchestrator.integration.broker.client.BrokerProducers;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.client.CamundaEnvironments;
import uz.osoncode.zeebeorch.routing.model.RouteTarget;
import uz.osoncode.zeebeorch.transport.adapter.Destination;

/** Workers written in the UI: their versions and deployment. */
@Service
@RequiredArgsConstructor
public class ManagedWorkerService {

    private final ManagedWorkerRepository workers;
    private final ManagedWorkerMapper mapper;
    private final RouteApi routes;
    private final WorkerApi registrations;
    private final SecretApi secrets;
    private final AuditApi audit;
    private final CamundaEnvironments environments;
    private final BrokerProducers brokers;

    public List<ManagedWorkerView> list(Caller caller) {
        caller.requireAnywhere(Role.VIEWER);
        return workers.findAll().stream().filter(worker -> caller.may(Role.VIEWER, worker.environment(), worker.tenantId(), worker.jobType())).toList();
    }

    @Transactional
    public UUID create(Caller caller, CreateManagedWorkerRequest request) {
        caller.require(Role.OPERATOR, request.environment(), request.tenantId(), request.jobType());
        environments.jobs(request.environment());
        UUID id = workers.insert(request, caller.name());
        audit.record(caller, "MANAGED_WORKER_CREATED", "MANAGED_WORKER", id.toString(), Map.of("name", request.name(), "jobType", request.jobType()));
        return id;
    }

    public List<VersionView> versions(Caller caller, UUID workerId) {
        find(caller, workerId, Role.VIEWER);
        return workers.findVersions(workerId).stream().map(version -> view(version, false)).toList();
    }

    public VersionView version(Caller caller, UUID versionId) {
        return view(findVersion(caller, versionId, Role.VIEWER), true);
    }

    @Transactional
    public UUID createVersion(Caller caller, UUID workerId, CreateVersionRequest request) {
        ManagedWorkerView worker = find(caller, workerId, Role.OPERATOR);
        if (request.secrets() != null) {
            caller.require(Role.OPERATOR, null, worker.tenantId(), null);
            secrets.requireUsable(worker.tenantId(), request.secrets().values());
        }
        if (request.libraries() != null) {
            LibraryRules.of(worker.language()).require(request.libraries());
        }
        if (request.camundaPermissions() != null && !request.camundaPermissions().isEmpty()) {
            // Camunda's API knows no job types, so the code can do as much there as someone with a right for the whole tenant
            caller.require(Role.OPERATOR, worker.environment(), worker.tenantId(), null);
            request.camundaPermissions().forEach(CamundaPermission::parse);
        }
        String transport = request.transport() == null ? brokers.getDefaultTransport() : request.transport();
        brokers.requireConfigured(transport);
        UUID id = workers.insertVersion(workerId, request, transport, request.limits() == null ? VersionLimits.DEFAULTS : request.limits(), LeaseTokens.fingerprint(request.sourceCode()), caller.name());
        workers.requestBuild(id);
        audit.record(caller, "VERSION_CREATED", "MANAGED_WORKER_VERSION", id.toString(), Map.of("worker", worker.name(), "sha256", LeaseTokens.fingerprint(request.sourceCode())));
        return id;
    }

    /** For builds that failed because a library could not be downloaded. */
    @Transactional
    public void rebuild(Caller caller, UUID versionId) {
        findVersion(caller, versionId, Role.OPERATOR);
        if (!workers.repeatBuild(versionId)) {
            throw OrchestratorException.conflict("only a failed build can be repeated");
        }
        audit.record(caller, "VERSION_REBUILT", "MANAGED_WORKER_VERSION", versionId.toString(), Map.of());
    }

    /** Creates the channel first, because a broker call has no place in the change of routes. */
    public UUID deploy(Caller caller, UUID versionId, DeployRequest request) {
        ManagedVersion version = findVersion(caller, versionId, Role.OPERATOR);
        if (!version.ready()) {
            throw OrchestratorException.conflict("the version is not built yet");
        }
        String destination = registrations.channelName(version.key(), MessageFormat.format("version {0}", versionId));
        brokers.get(version.transport()).ensureDestination(new Destination(destination, RuntimeService.CONSUMER_GROUP));
        return attach(caller, version, destination, request.weightBp());
    }

    private UUID attach(Caller caller, ManagedVersion version, String destination, Integer weightBp) {
        boolean alone = routes.refresh().pools().values().stream().noneMatch(pool -> pool.key().equals(version.key()) && pool.available() && !version.id().equals(pool.managedVersionId()));
        return routes.deploy(caller, mapper.toPoolRequest(version, destination), weightBp == null ? defaultWeight(alone) : weightBp);
    }

    private static int defaultWeight(boolean alone) {
        return alone ? RouteTarget.FULL_WEIGHT : 0;
    }

    public ManagedVersion findVersion(Caller caller, UUID versionId, Role role) {
        ManagedVersion version = workers.findVersion(versionId).orElseThrow(() -> OrchestratorException.notFound("version"));
        caller.require(role, version.key().environment(), version.key().tenantId(), version.key().jobType());
        return version;
    }

    private ManagedWorkerView find(Caller caller, UUID workerId, Role role) {
        ManagedWorkerView worker = workers.findById(workerId).orElseThrow(() -> OrchestratorException.notFound("managed worker"));
        caller.require(role, worker.environment(), worker.tenantId(), worker.jobType());
        return worker;
    }

    private VersionView view(ManagedVersion version, boolean withSource) {
        PoolState pool = routes.current().pools().values().stream().filter(found -> version.id().equals(found.managedVersionId())).findFirst().orElse(null);
        return mapper.toView(version, workers.findSecrets(version.id()), pool, withSource);
    }
}
