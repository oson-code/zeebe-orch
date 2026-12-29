package uz.osoncode.zeebeorch.orchestrator.feature.worker.controller;

import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import uz.osoncode.zeebeorch.api.worker.RegisterRequest;
import uz.osoncode.zeebeorch.api.worker.RegisterResponse;
import uz.osoncode.zeebeorch.api.worker.WorkerHeartbeatRequest;
import uz.osoncode.zeebeorch.api.worker.WorkerHeartbeatResponse;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.dto.WorkerView;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.service.WorkerService;

/** Registration and lifecycle of workers. */
@RestController
@RequestMapping("/v1/workers")
@RequiredArgsConstructor
public class WorkerController {

    private final WorkerService workers;

    @PostMapping("/register")
    public RegisterResponse register(Caller caller, @Valid @RequestBody RegisterRequest request) {
        return workers.register(caller, request);
    }

    @PostMapping("/{id}/heartbeat")
    public WorkerHeartbeatResponse heartbeat(Caller caller, @PathVariable String id, @Valid @RequestBody WorkerHeartbeatRequest request) {
        return workers.heartbeat(caller, id, request);
    }

    @DeleteMapping("/{id}")
    public WorkerHeartbeatResponse leave(Caller caller, @PathVariable String id) {
        return workers.leave(caller, id);
    }

    @GetMapping
    public List<WorkerView> list(Caller caller) {
        return workers.list(caller);
    }

    @PostMapping("/{id}/drain")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void drain(Caller caller, @PathVariable String id) {
        workers.drain(caller, id);
    }

    @PostMapping("/{id}/evict")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void evict(Caller caller, @PathVariable String id) {
        workers.evict(caller, id);
    }
}
