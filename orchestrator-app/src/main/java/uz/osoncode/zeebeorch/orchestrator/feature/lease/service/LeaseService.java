package uz.osoncode.zeebeorch.orchestrator.feature.lease.service;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.api.enums.EffectStatus;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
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
import uz.osoncode.zeebeorch.api.lease.Lease;
import uz.osoncode.zeebeorch.api.lease.LeaseHeartbeatResponse;
import uz.osoncode.zeebeorch.ledger.enums.AnswerResult;
import uz.osoncode.zeebeorch.ledger.enums.ClaimResult;
import uz.osoncode.zeebeorch.ledger.model.Claim;
import uz.osoncode.zeebeorch.ledger.model.Effect;
import uz.osoncode.zeebeorch.ledger.model.WorkerAnswer;
import uz.osoncode.zeebeorch.ledger.store.DispatchLedger;
import uz.osoncode.zeebeorch.ledger.store.EffectStore;
import uz.osoncode.zeebeorch.ledger.store.RecoveryStore;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.api.DispatchApi;
import uz.osoncode.zeebeorch.orchestrator.feature.lease.entity.LeasedJob;
import uz.osoncode.zeebeorch.orchestrator.feature.lease.mapper.LeaseMapper;
import uz.osoncode.zeebeorch.orchestrator.feature.lease.repository.LeasedJobRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.api.WorkerApi;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.client.CamundaEnvironments;
import uz.osoncode.zeebeorch.zeebe.job.AnswerRules;
import uz.osoncode.zeebeorch.zeebe.job.SettleReply;

/** Everything a worker may do with a job it received. Used by the REST and the gRPC API. */
@Service
@RequiredArgsConstructor
public class LeaseService {

    private final DispatchLedger ledger;
    private final EffectStore effects;
    private final RecoveryStore recovery;
    private final LeasedJobRepository jobs;
    private final LeaseMapper mapper;
    private final WorkerApi workers;
    private final DispatchApi dispatches;
    private final CamundaEnvironments environments;
    private final MeterRegistry metrics;
    private final Tracer tracer;

    /** Claims a job, or extends the claim. */
    @Transactional
    public LeaseHeartbeatResponse heartbeat(Caller caller, UUID dispatchId, Lease lease) {
        authorize(caller, dispatchId);
        DesiredState desired = workers.requireUsable(caller, lease.workerId());
        Claim claim = ledger.claim(mapper.toRef(dispatchId, lease));
        metrics.counter("zeebe.orch.claims", "result", claim.result().name()).increment();
        requireHeld(claim.result());
        return mapper.toResponse(claim, desired);
    }

    @Transactional(noRollbackFor = OrchestratorException.class)
    public AnswerResponse complete(Caller caller, UUID dispatchId, CompleteRequest request) {
        LeasedJob job = authorize(caller, dispatchId);
        refuse(AnswerRules.checkCompletion(job.kind(), job.listenerEvent(), request.result()));
        return answer(caller, dispatchId, request.lease(), mapper.toAnswer(request.result()));
    }

    @Transactional(noRollbackFor = OrchestratorException.class)
    public AnswerResponse fail(Caller caller, UUID dispatchId, FailRequest request) {
        authorize(caller, dispatchId);
        return answer(caller, dispatchId, request.lease(), mapper.toAnswer(request.failure()));
    }

    @Transactional(noRollbackFor = OrchestratorException.class)
    public AnswerResponse bpmnError(Caller caller, UUID dispatchId, BpmnErrorRequest request) {
        LeasedJob job = authorize(caller, dispatchId);
        refuse(AnswerRules.checkBpmnError(job.kind()));
        return answer(caller, dispatchId, request.lease(), mapper.toAnswer(request.error()));
    }

    /** Changes the job in Zeebe. The lease is checked first, outside of any transaction, because this calls Camunda. */
    public void change(Caller caller, UUID dispatchId, JobChangeRequest request) {
        LeasedJob job = authorize(caller, dispatchId);
        requireHeld(ledger.claim(mapper.toRef(dispatchId, request.lease())).result());
        SettleReply reply = environments.jobs(job.environment()).change(job.jobKey(), job.nativeLeaseToken(), request.retries(), request.priority(), request.timeoutMs());
        switch (reply.outcome()) {
            case ACCEPTED -> Optional.ofNullable(request.retries()).ifPresent(retries -> ledger.retriesChanged(dispatchId, retries));
            case JOB_GONE, NOT_ACTIVATED -> throw new OrchestratorException(ErrorCode.STALE_LEASE, "Camunda no longer lets this job be changed");
            case REJECTED -> throw OrchestratorException.invalid(reply.error());
            case UNAVAILABLE -> throw new OrchestratorException(ErrorCode.UPSTREAM_UNAVAILABLE, "Camunda cannot be reached");
        }
    }

    /** For a worker that stopped in the middle, such as code that was killed or a call that got no answer. */
    @Transactional
    public void abandon(Caller caller, UUID dispatchId, AbandonRequest request) {
        authorize(caller, dispatchId);
        workers.requireOwned(caller, request.lease().workerId());
        requireDone(recovery.abandon(mapper.toRef(dispatchId, request.lease()), request.reason() == null ? "the worker does not know what happened" : request.reason()));
        metrics.counter("zeebe.orch.answers", "type", "ABANDONED", "result", "ACCEPTED").increment();
        dispatches.settleSoon();
    }

    @Transactional
    public EffectBeginResponse beginEffect(Caller caller, UUID dispatchId, String name, EffectBeginRequest request) {
        authorize(caller, dispatchId);
        workers.requireUsable(caller, request.lease().workerId());
        Effect effect = effects.begin(mapper.toRef(dispatchId, request.lease()), name, request.beginToken());
        return switch (effect.result()) {
            case PROCEED -> new EffectBeginResponse(EffectStatus.PROCEED, null);
            case ALREADY_DONE -> new EffectBeginResponse(EffectStatus.ALREADY_DONE, mapper.toJsonValue(effect));
            case IN_DOUBT -> new EffectBeginResponse(EffectStatus.IN_DOUBT, null);
            case STALE -> throw stale();
        };
    }

    @Transactional
    public void finishEffect(Caller caller, UUID dispatchId, String name, EffectFinishRequest request) {
        authorize(caller, dispatchId);
        requireDone(effects.finish(mapper.toRef(dispatchId, request.lease()), name, mapper.toJsonText(request.result())));
    }

    @Transactional
    public void releaseEffect(Caller caller, UUID dispatchId, String name, EffectReleaseRequest request) {
        authorize(caller, dispatchId);
        requireDone(effects.release(mapper.toRef(dispatchId, request.lease()), name));
    }

    /** A refused answer is kept as evidence for the person who decides about the job, so a refusal must not roll back. */
    private AnswerResponse answer(Caller caller, UUID dispatchId, Lease lease, WorkerAnswer answer) {
        workers.requireOwned(caller, lease.workerId());
        AnswerResult result = ledger.answer(mapper.toRef(dispatchId, lease), answer);
        metrics.counter("zeebe.orch.answers", "type", answer.type().name(), "result", result.name()).increment();
        return switch (result) {
            case ACCEPTED -> {
                dispatches.settleSoon();
                yield new AnswerResponse(dispatchId, false);
            }
            case REPEATED -> new AnswerResponse(dispatchId, true);
            case ALREADY_SETTLED -> throw new OrchestratorException(ErrorCode.ALREADY_SETTLED, "a different answer was stored before");
            case NOT_CLAIMED -> throw new OrchestratorException(ErrorCode.NOT_CLAIMED, "send a lease heartbeat before starting the work");
            case STALE -> throw stale();
            case UNKNOWN -> throw OrchestratorException.notFound("dispatch");
        };
    }

    /** Answers "not found" to callers without a grant, so nobody can probe for jobs of others. */
    private LeasedJob authorize(Caller caller, UUID dispatchId) {
        LeasedJob job = jobs.find(dispatchId)
                .filter(found -> caller.may(Role.WORKER, found.environment(), found.tenantId(), found.jobType()) || caller.may(Role.RUNTIME, found.environment(), found.tenantId(), found.jobType()))
                .orElseThrow(() -> OrchestratorException.notFound("dispatch"));
        Span span = tracer.currentSpan();
        if (span != null) {
            span.tag("zeebe.job_key", String.valueOf(job.jobKey())).tag("zeebe.job_type", job.jobType()).tag("zeebe_orch.dispatch_id", dispatchId.toString());
        }
        return job;
    }

    private static void requireHeld(ClaimResult result) {
        switch (result) {
            case HELD_BY_CALLER -> { }
            case HELD_BY_OTHER -> throw new OrchestratorException(ErrorCode.ALREADY_CLAIMED, "another worker claimed the job first");
            case STALE -> throw stale();
            case UNKNOWN -> throw OrchestratorException.notFound("dispatch");
        }
    }

    private static void requireDone(boolean done) {
        if (!done) {
            throw stale();
        }
    }

    private static void refuse(Optional<String> problem) {
        problem.ifPresent(text -> {
            throw new OrchestratorException(ErrorCode.ANSWER_NOT_ALLOWED, text);
        });
    }

    private static OrchestratorException stale() {
        return new OrchestratorException(ErrorCode.STALE_LEASE, "the lease is over; stop working on this job");
    }
}
