package uz.osoncode.zeebeorch.orchestrator.feature.route.entity;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteSettings;
import uz.osoncode.zeebeorch.routing.model.RouteKey;

/** A stored route without its targets. */
public record RouteEntity(UUID id, RouteKey key, Map<String, String> headerMatchers, RouteSettings settings, long version, String updatedBy, Instant updatedAt) {
}
