package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.dto;

import java.time.Instant;
import java.util.UUID;
import uz.osoncode.zeebeorch.ledger.enums.DispatchState;

/** A run in lists. Keys are text, because JavaScript loses digits of large numbers. */
public record DispatchView(UUID id, String environment, String tenantId, String jobType, String jobKey, String jobKind, String processInstanceKey, String bpmnProcessId, String elementId, UUID poolId,
                           int attempt, DispatchState state, String workerId, String holdReason, boolean cancelRequested, String traceId, Instant createdAt, Instant claimedAt, Instant finishedAt) {
}
