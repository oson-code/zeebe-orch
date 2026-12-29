package uz.osoncode.zeebeorch.orchestrator.feature.audit.api;

import java.util.Map;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;

/** Records who changed what. Call it in the transaction of the change, so there is never one without the other. */
public interface AuditApi {

    /**
     * @param detail what changed. Never put secrets, tokens or process variables here.
     */
    void record(Caller actor, String action, String subjectType, String subjectId, Map<String, Object> detail);
}
