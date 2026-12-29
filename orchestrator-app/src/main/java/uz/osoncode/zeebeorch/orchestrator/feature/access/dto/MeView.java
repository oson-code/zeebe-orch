package uz.osoncode.zeebeorch.orchestrator.feature.access.dto;

import java.util.List;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Grant;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.PrincipalType;

/** Who is signed in and what they may do. */
public record MeView(PrincipalType type, String id, String name, List<Grant> grants) {
}
