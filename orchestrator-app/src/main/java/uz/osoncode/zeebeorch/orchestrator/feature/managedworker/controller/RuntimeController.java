package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.controller;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;
import uz.osoncode.zeebeorch.api.runtime.Assignment;
import uz.osoncode.zeebeorch.api.runtime.BuildResult;
import uz.osoncode.zeebeorch.api.runtime.BuildTask;
import uz.osoncode.zeebeorch.api.runtime.ClaimBuildRequest;
import uz.osoncode.zeebeorch.api.runtime.Program;
import uz.osoncode.zeebeorch.api.runtime.RegisterRuntimeRequest;
import uz.osoncode.zeebeorch.api.worker.RegisterResponse;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.service.RuntimeService;

/** The API of the managed runtimes and the compiler. */
@RestController
@RequestMapping("/v1/runtime")
@RequiredArgsConstructor
public class RuntimeController {

    private final RuntimeService runtimes;

    @GetMapping("/assignments")
    public List<Assignment> assignments(Caller caller, @RequestParam WorkerLanguage language) {
        return runtimes.assignments(caller, language);
    }

    @GetMapping("/versions/{versionId}/program")
    public Program program(Caller caller, @PathVariable UUID versionId) {
        return runtimes.program(caller, versionId);
    }

    @PostMapping("/versions/{versionId}/workers")
    public RegisterResponse register(Caller caller, @PathVariable UUID versionId, @Valid @RequestBody RegisterRuntimeRequest request) {
        return runtimes.register(caller, versionId, request);
    }

    /** Answers 204 when there is nothing to compile. */
    @PostMapping("/builds/claim")
    public ResponseEntity<BuildTask> claimBuild(Caller caller, @Valid @RequestBody ClaimBuildRequest request) {
        return runtimes.claimBuild(caller, request).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/builds/{versionId}/result")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void finishBuild(Caller caller, @PathVariable UUID versionId, @Valid @RequestBody BuildResult result) {
        runtimes.finishBuild(caller, versionId, result);
    }
}
