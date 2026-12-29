package uz.osoncode.zeebeorch.orchestrator.feature.route.dto;

import java.util.List;
import java.util.UUID;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.routing.enums.PoolKind;

/** A pool in lists. A version number is only there for workers written in the UI. */
public record PoolView(UUID id, String environment, String tenantId, String jobType, PoolKind kind, UUID managedVersionId, Integer versionNumber, String transport, String destination, String consumerGroup,
                       DesiredState desiredState, boolean available, List<String> workers) {
}
