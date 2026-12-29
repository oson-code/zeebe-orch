package uz.osoncode.zeebeorch.orchestrator.feature.lease.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import uz.osoncode.zeebeorch.api.lease.AbandonRequest;
import uz.osoncode.zeebeorch.api.lease.AnswerResponse;
import uz.osoncode.zeebeorch.api.lease.BpmnErrorRequest;
import uz.osoncode.zeebeorch.api.lease.CompleteRequest;
import uz.osoncode.zeebeorch.api.lease.EffectBeginRequest;
import uz.osoncode.zeebeorch.api.lease.EffectBeginResponse;
import uz.osoncode.zeebeorch.api.lease.EffectFinishRequest;
import uz.osoncode.zeebeorch.api.lease.EffectReleaseRequest;
import uz.osoncode.zeebeorch.api.lease.FailRequest;
import uz.osoncode.zeebeorch.api.lease.JobChangeRequest;
import uz.osoncode.zeebeorch.api.lease.LeaseHeartbeatRequest;
import uz.osoncode.zeebeorch.api.lease.LeaseHeartbeatResponse;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.lease.service.LeaseService;

/** The calls a worker makes about a job. */
@RestController
@RequestMapping("/v1/leases/{dispatchId}")
@RequiredArgsConstructor
public class LeaseController {

    private final LeaseService leases;

    @PostMapping("/heartbeat")
    public LeaseHeartbeatResponse heartbeat(Caller caller, @PathVariable UUID dispatchId, @Valid @RequestBody LeaseHeartbeatRequest request) {
        return leases.heartbeat(caller, dispatchId, request.lease());
    }

    @PostMapping("/complete")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public AnswerResponse complete(Caller caller, @PathVariable UUID dispatchId, @Valid @RequestBody CompleteRequest request) {
        return leases.complete(caller, dispatchId, request);
    }

    @PostMapping("/fail")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public AnswerResponse fail(Caller caller, @PathVariable UUID dispatchId, @Valid @RequestBody FailRequest request) {
        return leases.fail(caller, dispatchId, request);
    }

    @PostMapping("/bpmn-error")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public AnswerResponse bpmnError(Caller caller, @PathVariable UUID dispatchId, @Valid @RequestBody BpmnErrorRequest request) {
        return leases.bpmnError(caller, dispatchId, request);
    }

    @PostMapping("/abandon")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void abandon(Caller caller, @PathVariable UUID dispatchId, @Valid @RequestBody AbandonRequest request) {
        leases.abandon(caller, dispatchId, request);
    }

    @PatchMapping("/job")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void change(Caller caller, @PathVariable UUID dispatchId, @Valid @RequestBody JobChangeRequest request) {
        leases.change(caller, dispatchId, request);
    }

    @PostMapping("/effects/{name}/begin")
    public EffectBeginResponse beginEffect(Caller caller, @PathVariable UUID dispatchId, @PathVariable @Size(max = 128) String name, @Valid @RequestBody EffectBeginRequest request) {
        return leases.beginEffect(caller, dispatchId, name, request);
    }

    @PostMapping("/effects/{name}/finish")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void finishEffect(Caller caller, @PathVariable UUID dispatchId, @PathVariable @Size(max = 128) String name, @Valid @RequestBody EffectFinishRequest request) {
        leases.finishEffect(caller, dispatchId, name, request);
    }

    @PostMapping("/effects/{name}/release")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void releaseEffect(Caller caller, @PathVariable UUID dispatchId, @PathVariable @Size(max = 128) String name, @Valid @RequestBody EffectReleaseRequest request) {
        leases.releaseEffect(caller, dispatchId, name, request);
    }
}
