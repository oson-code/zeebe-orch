package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.entity;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;
import uz.osoncode.zeebeorch.api.runtime.VersionLimits;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.enums.BuildStatus;
import uz.osoncode.zeebeorch.routing.model.RouteKey;

/** A stored version together with its worker. */
public record ManagedVersion(UUID id, UUID workerId, String workerName, RouteKey key, WorkerLanguage language, int number, String sourceCode, String sourceSha256, String transport, Map<String, String> libraries, VersionLimits limits,
                             List<String> egressAllowlist, List<String> camundaPermissions, BuildStatus buildStatus, String buildLog, String createdBy, Instant createdAt) {

    /** @return whether a runtime can run it. */
    public boolean ready() {
        return buildStatus == BuildStatus.READY;
    }
}
