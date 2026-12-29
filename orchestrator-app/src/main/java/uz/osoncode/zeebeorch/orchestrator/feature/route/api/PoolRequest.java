package uz.osoncode.zeebeorch.orchestrator.feature.route.api;

import java.util.UUID;
import uz.osoncode.zeebeorch.routing.enums.PoolKind;
import uz.osoncode.zeebeorch.routing.model.RouteKey;

/** A pool to find or create. */
public record PoolRequest(RouteKey key, PoolKind kind, UUID managedVersionId, String transport, String destination, String consumerGroup) {
}
