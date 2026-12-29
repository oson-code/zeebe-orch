package uz.osoncode.zeebeorch.api.lease;

import java.time.Instant;
import uz.osoncode.zeebeorch.api.enums.DesiredState;

/**
 * The lease is held.
 *
 * @param leaseExpiresAt  when it ends without another heartbeat.
 * @param cancelRequested the process was cancelled: stop working on the job.
 * @param desiredState    whether the worker should stop taking new jobs.
 */
public record LeaseHeartbeatResponse(Instant leaseExpiresAt, boolean cancelRequested, DesiredState desiredState) {
}
