package uz.osoncode.zeebeorch.orchestrator.feature.worker.entity;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.enums.DrainReason;
import uz.osoncode.zeebeorch.routing.enums.WorkerState;

/** A stored worker. */
public record WorkerEntity(String id, String owner, long ownerEpoch, WorkerState state, List<String> capabilities, Map<String, String> metadata, Instant registeredAt, Instant lastHeartbeatAt,
                           Instant drainDeadline, DrainReason drainReason) {
}
