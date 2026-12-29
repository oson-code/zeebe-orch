package uz.osoncode.zeebeorch.orchestrator.feature.audit.controller;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.osoncode.zeebeorch.orchestrator.common.web.PageResponse;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.audit.dto.AuditView;
import uz.osoncode.zeebeorch.orchestrator.feature.audit.service.AuditService;

@RestController
@RequestMapping("/v1/audit")
@RequiredArgsConstructor
@Validated
public class AuditController {

    private final AuditService audit;

    @GetMapping
    public PageResponse<AuditView> find(Caller caller, @RequestParam(required = false) String subjectType, @RequestParam(required = false) String subjectId,
                                        @RequestParam(defaultValue = "0") @PositiveOrZero int pageNumber, @RequestParam(defaultValue = "20") @Positive @Max(200) int pageSize) {
        return audit.find(caller, subjectType, subjectId, pageNumber, pageSize);
    }
}
