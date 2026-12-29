package uz.osoncode.zeebeorch.orchestrator.feature.route.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.List;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteSettings;

/** Changes a route. The version is the one read before, so nobody overwrites a change they have not seen. */
public record UpdateRouteRequest(@Positive long version, @Valid @NotNull RouteSettings settings, @NotNull List<@Valid TargetDto> targets) {
}
