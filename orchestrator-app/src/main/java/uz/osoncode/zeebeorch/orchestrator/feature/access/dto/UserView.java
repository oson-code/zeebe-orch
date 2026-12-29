package uz.osoncode.zeebeorch.orchestrator.feature.access.dto;

import java.util.UUID;

/** A person in lists. */
public record UserView(UUID id, String username, String displayName, boolean enabled, boolean locked) {
}
