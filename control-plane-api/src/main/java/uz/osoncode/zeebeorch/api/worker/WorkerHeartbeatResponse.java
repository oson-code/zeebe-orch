package uz.osoncode.zeebeorch.api.worker;

import java.time.Instant;
import uz.osoncode.zeebeorch.api.enums.DesiredState;

/**
 * What the orchestrator wants.
 *
 * @param state         the worker's state.
 * @param desiredState  what to do.
 * @param drainDeadline when draining ends by force, or null.
 * @param drainReason   why it drains or was stopped: REQUESTED, LEFT or LOST; else null. After LOST, register again.
 * @param inFlight      jobs the worker holds, as the orchestrator sees it.
 */
public record WorkerHeartbeatResponse(String state, DesiredState desiredState, Instant drainDeadline, String drainReason, long inFlight) {
}
