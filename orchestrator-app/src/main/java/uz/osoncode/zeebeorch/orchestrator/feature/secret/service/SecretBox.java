package uz.osoncode.zeebeorch.orchestrator.feature.secret.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.text.MessageFormat;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.config.SecretProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.entity.SealedSecret;

/** Encrypts and decrypts with AES-256-GCM. The tenant and name are part of the seal, so rows cannot be swapped. */
@Component
public class SecretBox {

    private static final String CIPHER = "AES/GCM/NoPadding";
    private static final int KEY_BYTES = 32;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final Map<String, SecretKeySpec> keys = new HashMap<>();
    private final String activeKey;
    private final SecureRandom random = new SecureRandom();

    public SecretBox(SecretProperties properties) {
        activeKey = properties.activeKey();
        properties.keys().forEach((id, text) -> {
            byte[] key = Base64.getDecoder().decode(text);
            if (key.length != KEY_BYTES) {
                throw new IllegalArgumentException(MessageFormat.format("the secret key {0} must have 32 bytes", id));
            }
            keys.put(id, new SecretKeySpec(key, "AES"));
        });
    }

    /** What sealing produced. */
    public record Sealed(String keyId, byte[] nonce, byte[] cipherText) {
    }

    public Sealed seal(String tenantId, String name, String value) {
        if (activeKey == null || activeKey.isBlank()) {
            throw OrchestratorException.conflict("no encryption key is configured, so secrets cannot be stored");
        }
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        return new Sealed(activeKey, nonce, run(Cipher.ENCRYPT_MODE, activeKey, nonce, tenantId, name, value.getBytes(StandardCharsets.UTF_8)));
    }

    public String open(SealedSecret secret) {
        return new String(run(Cipher.DECRYPT_MODE, secret.keyId(), secret.nonce(), secret.tenantId(), secret.name(), secret.cipherText()), StandardCharsets.UTF_8);
    }

    private byte[] run(int mode, String keyId, byte[] nonce, String tenantId, String name, byte[] input) {
        SecretKeySpec key = keys.get(keyId);
        if (key == null) {
            throw new IllegalStateException(MessageFormat.format("the secret key {0} is not configured", keyId));
        }
        try {
            Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(MessageFormat.format("{0}\n{1}", tenantId, name).getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(input);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("a secret could not be encrypted or decrypted", e);
        }
    }
}
