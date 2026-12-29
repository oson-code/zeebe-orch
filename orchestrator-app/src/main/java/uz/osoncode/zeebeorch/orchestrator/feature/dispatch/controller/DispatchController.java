package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.controller;

import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import uz.osoncode.zeebeorch.orchestrator.common.web.PageResponse;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.dto.DecisionRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.dto.DispatchDetail;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.dto.DispatchQuery;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.dto.DispatchView;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service.DispatchService;

/** Runs of jobs, for people. */
@RestController
@RequestMapping("/v1/dispatches")
@RequiredArgsConstructor
public class DispatchController {

    private final DispatchService dispatches;

    @GetMapping
    public PageResponse<DispatchView> find(Caller caller, @Valid DispatchQuery query) {
        return dispatches.find(caller, query);
    }

    @GetMapping("/{id}")
    public DispatchDetail get(Caller caller, @PathVariable UUID id) {
        return dispatches.get(caller, id);
    }

    @PostMapping("/{id}/decision")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decide(Caller caller, @PathVariable UUID id, @Valid @RequestBody DecisionRequest request) {
        dispatches.decide(caller, id, request);
    }
}
