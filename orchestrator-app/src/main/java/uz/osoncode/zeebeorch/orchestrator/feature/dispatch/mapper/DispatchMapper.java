package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.mapper;

import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.api.answer.Completion;
import uz.osoncode.zeebeorch.orchestrator.common.util.Json;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.dto.DecisionRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.repository.DispatchRepository;

@Component
@RequiredArgsConstructor
public class DispatchMapper {

    private final Json json;

    public List<DispatchRepository.GrantFilter> toFilters(Caller caller, Role role) {
        return caller.grants().stream().filter(grant -> grant.role().includes(role))
                .map(grant -> new DispatchRepository.GrantFilter(grant.environment(), grant.tenantId(), toLike(grant.jobTypePattern()))).toList();
    }

    public Completion toCompletion(DecisionRequest request) {
        return Completion.of(request.variables() == null ? Map.of() : request.variables());
    }

    public Map<String, Object> toPayload(DecisionRequest request) {
        return json.toMap(toCompletion(request));
    }

    private static String toLike(String pattern) {
        return pattern == null ? null : pattern.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_").replace("*", "%");
    }
}
