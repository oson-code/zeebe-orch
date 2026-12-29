package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.mapper;

import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.api.runtime.Assignment;
import uz.osoncode.zeebeorch.api.runtime.BuildTask;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Grant;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.PrincipalType;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.api.CamundaActor;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto.VersionView;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.entity.ManagedVersion;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.service.RuntimeService;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolState;
import uz.osoncode.zeebeorch.routing.enums.PoolKind;

@Component
public class ManagedWorkerMapper {

    public VersionView toView(ManagedVersion version, Map<String, UUID> secrets, PoolState pool, boolean withSource) {
        return new VersionView(version.id(), version.number(), withSource ? version.sourceCode() : null, version.sourceSha256(), version.transport(), version.libraries(), version.limits(), version.egressAllowlist(), version.camundaPermissions(),
                secrets, version.buildStatus(), version.buildLog(), pool == null ? null : new VersionView.DeployedPool(pool.id(), pool.desiredState(), pool.workers().size()), version.createdBy(),
                version.createdAt());
    }

    public Assignment toAssignment(ManagedVersion version, PoolState pool) {
        return new Assignment(version.id(), pool.id(), version.workerName(), version.number(), version.key().environment(), version.key().tenantId(), version.key().jobType(), version.language(),
                pool.transport(), pool.destination(), pool.consumerGroup(), pool.desiredState(), version.limits(), version.egressAllowlist(), version.camundaPermissions());
    }

    /** The version acts with its own name and only within its tenant, whatever the runtime itself may do. */
    public CamundaActor toActor(ManagedVersion version) {
        Caller caller = new Caller(PrincipalType.TOKEN, MessageFormat.format("version-{0}", version.id()), MessageFormat.format("{0} v{1}", version.workerName(), version.number()),
                List.of(new Grant(Role.OPERATOR, version.key().environment(), version.key().tenantId(), null)));
        return new CamundaActor(caller, version.key().environment(), version.key().tenantId());
    }

    public BuildTask toBuildTask(ManagedVersion version) {
        return new BuildTask(version.id(), version.language(), version.sourceCode(), version.libraries());
    }

    public PoolRequest toPoolRequest(ManagedVersion version, String destination) {
        return new PoolRequest(version.key(), PoolKind.MANAGED, version.id(), version.transport(), destination, RuntimeService.CONSUMER_GROUP);
    }
}
