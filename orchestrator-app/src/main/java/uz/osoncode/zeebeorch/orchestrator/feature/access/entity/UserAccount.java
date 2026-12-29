package uz.osoncode.zeebeorch.orchestrator.feature.access.entity;

import java.text.MessageFormat;
import java.time.Instant;
import java.util.UUID;

/** A person who signs in with a password kept here. */
public record UserAccount(UUID id, String username, String passwordHash, String displayName, boolean enabled, Instant lockedUntil) {

    @Override
    public String toString() {
        return MessageFormat.format("UserAccount[username={0}]", username);
    }
}
