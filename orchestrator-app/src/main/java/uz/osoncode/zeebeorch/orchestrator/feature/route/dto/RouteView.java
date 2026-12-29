package uz.osoncode.zeebeorch.orchestrator.feature.route.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.Guardrail;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteSettings;

/** A route with everything the UI shows about it. */
public record RouteView(UUID id, String environment, String tenantId, String jobType, Map<String, String> headerMatchers, RouteSettings settings, List<TargetDto> targets, Guardrail guardrail,
                        long version, String updatedBy, Instant updatedAt) {
}
