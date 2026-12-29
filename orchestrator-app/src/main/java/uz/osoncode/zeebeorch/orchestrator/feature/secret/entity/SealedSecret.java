package uz.osoncode.zeebeorch.orchestrator.feature.secret.entity;

import java.util.UUID;

/** An encrypted secret. */
public record SealedSecret(UUID id, String tenantId, String name, String keyId, byte[] nonce, byte[] cipherText) {
}
