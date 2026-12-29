package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.controller;

import jakarta.validation.Valid;
import java.util.List;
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
import uz.osoncode.zeebeorch.orchestrator.common.web.Created;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto.CreateManagedWorkerRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto.CreateVersionRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto.DeployRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto.ManagedWorkerView;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto.VersionView;
import uz.osoncode.zeebeorch.orchestrator.feature.managedworker.service.ManagedWorkerService;

/** Workers written in the UI. */
@RestController
@RequestMapping("/v1/managed-workers")
@RequiredArgsConstructor
public class ManagedWorkerController {

    private final ManagedWorkerService workers;

    @GetMapping
    public List<ManagedWorkerView> list(Caller caller) {
        return workers.list(caller);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Created create(Caller caller, @Valid @RequestBody CreateManagedWorkerRequest request) {
        return new Created(workers.create(caller, request));
    }

    @GetMapping("/{id}/versions")
    public List<VersionView> versions(Caller caller, @PathVariable UUID id) {
        return workers.versions(caller, id);
    }

    @PostMapping("/{id}/versions")
    @ResponseStatus(HttpStatus.CREATED)
    public Created createVersion(Caller caller, @PathVariable UUID id, @Valid @RequestBody CreateVersionRequest request) {
        return new Created(workers.createVersion(caller, id, request));
    }

    @GetMapping("/versions/{versionId}")
    public VersionView version(Caller caller, @PathVariable UUID versionId) {
        return workers.version(caller, versionId);
    }

    @PostMapping("/versions/{versionId}/rebuild")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void rebuild(Caller caller, @PathVariable UUID versionId) {
        workers.rebuild(caller, versionId);
    }

    /** Answers with the id of the pool. */
    @PostMapping("/versions/{versionId}/deploy")
    public Created deploy(Caller caller, @PathVariable UUID versionId, @Valid @RequestBody DeployRequest request) {
        return new Created(workers.deploy(caller, versionId, request));
    }
}
