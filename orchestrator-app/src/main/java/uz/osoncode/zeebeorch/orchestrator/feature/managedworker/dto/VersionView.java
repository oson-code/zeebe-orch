package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.api.runtime.VersionLimits;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.enums.BuildStatus;

/**
 * A version.
 *
 * @param sourceCode null in lists.
 * @param transport  the broker that carries its jobs.
 * @param secrets    secret ids by the name the code uses.
 * @param pool       where it is deployed, or null.
 */
public record VersionView(UUID id, int versionNumber, String sourceCode, String sourceSha256, String transport, Map<String, String> libraries, VersionLimits limits, List<String> egressAllowlist, List<String> camundaPermissions, Map<String, UUID> secrets,
                          BuildStatus buildStatus, String buildLog, DeployedPool pool, String createdBy, Instant createdAt) {

    /** The pool of a deployed version. */
    public record DeployedPool(UUID id, DesiredState desiredState, int workers) {
    }
}
