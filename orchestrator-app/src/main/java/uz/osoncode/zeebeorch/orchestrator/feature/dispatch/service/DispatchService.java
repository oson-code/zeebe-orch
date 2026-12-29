package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service;

import io.micrometer.core.instrument.MeterRegistry;
import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.ledger.enums.HoldDecision;
import uz.osoncode.zeebeorch.ledger.store.RecoveryStore;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.common.web.PageResponse;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.audit.api.AuditApi;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.dto.DecisionRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.dto.DispatchDetail;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.dto.DispatchQuery;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.dto.DispatchView;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.mapper.DispatchMapper;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.repository.DispatchRepository;
import uz.osoncode.zeebeorch.transport.envelope.JobKind;
import uz.osoncode.zeebeorch.zeebe.job.AnswerRules;

/** What people see of runs, and their decisions about held jobs. */
@Service
@RequiredArgsConstructor
public class DispatchService {

    private final DispatchRepository dispatches;
    private final RecoveryStore recovery;
    private final DispatchMapper mapper;
    private final FlowSignals signals;
    private final AuditApi audit;
    private final MeterRegistry metrics;

    public PageResponse<DispatchView> find(Caller caller, DispatchQuery query) {
        caller.requireAnywhere(Role.VIEWER);
        List<DispatchRepository.GrantFilter> grants = mapper.toFilters(caller, Role.VIEWER);
        return new PageResponse<>(dispatches.find(grants, query), dispatches.count(grants, query));
    }

    public DispatchDetail get(Caller caller, UUID id) {
        DispatchView run = find(caller, id, Role.VIEWER);
        long jobKey = Long.parseLong(run.jobKey());
        boolean seesData = caller.may(Role.OPERATOR, run.environment(), run.tenantId(), run.jobType());
        return new DispatchDetail(run, dispatches.findRuns(run.environment(), jobKey), dispatches.findSteps(run.environment(), jobKey), dispatches.findCommands(id),
                seesData ? dispatches.findAnswers(id) : null);
    }

    @Transactional
    public void decide(Caller caller, UUID id, DecisionRequest request) {
        DispatchView run = find(caller, id, Role.OPERATOR);
        if (request.decision() == HoldDecision.COMPLETE) {
            requireAllowed(run, request);
        }
        recovery.decide(id, request.decision(), mapper.toPayload(request), caller.name());
        audit.record(caller, MessageFormat.format("HELD_JOB_{0}", request.decision()), "DISPATCH", id.toString(), Map.of("reason", request.reason()));
        metrics.counter("zeebe.orch.decisions", "decision", request.decision().name()).increment();
        signals.getSettle().raise();
    }

    /** Zeebe would refuse such an answer, and the job would be held again. */
    private void requireAllowed(DispatchView run, DecisionRequest request) {
        AnswerRules.checkCompletion(JobKind.valueOf(run.jobKind()), null, mapper.toCompletion(request)).ifPresent(problem -> {
            throw new OrchestratorException(ErrorCode.ANSWER_NOT_ALLOWED, problem);
        });
    }

    private DispatchView find(Caller caller, UUID id, Role role) {
        DispatchView run = dispatches.findById(id).filter(found -> caller.may(Role.VIEWER, found.environment(), found.tenantId(), found.jobType())).orElseThrow(() -> OrchestratorException.notFound("dispatch"));
        caller.require(role, run.environment(), run.tenantId(), run.jobType());
        return run;
    }
}
