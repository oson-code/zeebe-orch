package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import uz.osoncode.zeebeorch.ledger.enums.DispatchState;

/** Which runs to list. Null means any. */
public record DispatchQuery(DispatchState state, String environment, String tenantId, String jobType, Long jobKey, Long processInstanceKey, String workerId, @PositiveOrZero Integer pageNumber,
                            @Positive @Max(200) Integer pageSize) {

    public DispatchQuery {
        pageNumber = pageNumber == null ? 0 : pageNumber;
        pageSize = pageSize == null ? 20 : pageSize;
    }
}
