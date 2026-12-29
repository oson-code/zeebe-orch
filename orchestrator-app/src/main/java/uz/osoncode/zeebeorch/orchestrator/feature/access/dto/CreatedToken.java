package uz.osoncode.zeebeorch.orchestrator.feature.access.dto;

import java.text.MessageFormat;
import java.util.UUID;

/** A new token. The secret is not stored and cannot be shown again. */
public record CreatedToken(UUID id, String token) {

    @Override
    public String toString() {
        return MessageFormat.format("CreatedToken[id={0}]", id);
    }
}
