package uz.osoncode.zeebeorch.api.runtime;

import java.util.List;
import java.util.UUID;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;

/**
 * A version that a runtime should run.
 *
 * @param desiredState RUNNING, or DRAINING to finish the current jobs and stop.
 */
public record Assignment(UUID versionId, UUID poolId, String workerName, int versionNumber, String environment, String tenantId, String jobType, WorkerLanguage language, String transport, String destination,
                         String consumerGroup, DesiredState desiredState, VersionLimits limits, List<String> egressAllowlist, List<String> camundaPermissions) {
}
