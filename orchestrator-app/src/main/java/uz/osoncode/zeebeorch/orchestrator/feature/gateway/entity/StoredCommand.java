package uz.osoncode.zeebeorch.orchestrator.feature.gateway.entity;

import uz.osoncode.zeebeorch.orchestrator.feature.gateway.enums.IdempotencyState;

/** A command sent with an Idempotency-Key, and its answer once there is one. */
public record StoredCommand(String requestHash, IdempotencyState state, int statusCode, String contentType, byte[] body) {
}
