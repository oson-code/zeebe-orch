package uz.osoncode.zeebeorch.orchestrator.feature.lease.mapper;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.api.answer.BusinessError;
import uz.osoncode.zeebeorch.api.answer.Completion;
import uz.osoncode.zeebeorch.api.answer.Failure;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.api.lease.Lease;
import uz.osoncode.zeebeorch.api.lease.LeaseHeartbeatResponse;
import uz.osoncode.zeebeorch.ledger.enums.AnswerType;
import uz.osoncode.zeebeorch.ledger.model.Claim;
import uz.osoncode.zeebeorch.ledger.model.Effect;
import uz.osoncode.zeebeorch.ledger.model.LeaseRef;
import uz.osoncode.zeebeorch.ledger.model.WorkerAnswer;
import uz.osoncode.zeebeorch.orchestrator.common.util.Json;

@Component
@RequiredArgsConstructor
public class LeaseMapper {

    private final Json json;

    public LeaseRef toRef(UUID dispatchId, Lease lease) {
        return new LeaseRef(dispatchId, lease.leaseToken(), lease.fencingEpoch(), lease.workerId(), lease.claimId());
    }

    public WorkerAnswer toAnswer(Completion completion) {
        return new WorkerAnswer(AnswerType.COMPLETE, json.toMap(completion));
    }

    public WorkerAnswer toAnswer(Failure failure) {
        return new WorkerAnswer(AnswerType.FAIL, json.toMap(failure));
    }

    public WorkerAnswer toAnswer(BusinessError error) {
        return new WorkerAnswer(AnswerType.BPMN_ERROR, json.toMap(error));
    }

    public LeaseHeartbeatResponse toResponse(Claim claim, DesiredState desiredState) {
        return new LeaseHeartbeatResponse(claim.leaseExpiresAt(), claim.cancelRequested(), desiredState);
    }

    public Object toJsonValue(Effect effect) {
        return json.value(effect.storedJson());
    }

    public String toJsonText(Object result) {
        return json.write(result);
    }
}
