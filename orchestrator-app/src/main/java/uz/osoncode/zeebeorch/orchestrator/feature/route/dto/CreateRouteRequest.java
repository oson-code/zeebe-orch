package uz.osoncode.zeebeorch.orchestrator.feature.route.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteSettings;

/** Adds a route. Without targets it takes effect once a worker registers. */
public record CreateRouteRequest(@NotBlank String environment, @NotBlank String tenantId, @NotBlank String jobType, @NotNull Map<String, String> headerMatchers, @Valid @NotNull RouteSettings settings,
                                 @NotNull List<@Valid TargetDto> targets) {
}
