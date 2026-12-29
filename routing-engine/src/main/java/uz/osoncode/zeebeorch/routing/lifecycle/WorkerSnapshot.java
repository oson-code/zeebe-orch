package uz.osoncode.zeebeorch.routing.lifecycle;

import java.time.Instant;
import uz.osoncode.zeebeorch.routing.enums.WorkerState;

/**
 * What the reconciler needs to know about a worker.
 *
 * @param state           the current state.
 * @param lastHeartbeatAt the last heartbeat.
 * @param drainDeadline   when draining ends by force, or null when not draining.
 * @param inFlight        live runs the worker holds.
 */
public record WorkerSnapshot(WorkerState state, Instant lastHeartbeatAt, Instant drainDeadline, long inFlight) {
}
