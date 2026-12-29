package uz.osoncode.zeebeorch.orchestrator.feature.worker.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import uz.osoncode.zeebeorch.routing.enums.WorkerState;

/** A worker in lists. */
public record WorkerView(String id, String owner, WorkerState state, List<String> capabilities, Map<String, String> metadata, Instant registeredAt, Instant lastHeartbeatAt, Instant drainDeadline,
                         String drainReason, long inFlight, List<ServedPool> pools) {

    /** A pool the worker belongs to. */
    public record ServedPool(UUID poolId, String environment, String tenantId, String jobType, String transport, String destination) {
    }
}
