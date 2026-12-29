package uz.osoncode.zeebeorch.api.worker;

import jakarta.validation.constraints.Positive;

/**
 * Shows that a worker is alive.
 *
 * @param ownerEpoch from registration.
 */
public record WorkerHeartbeatRequest(@Positive long ownerEpoch) {
}
