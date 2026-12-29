package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.api;

import java.util.UUID;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;

/** What other features may do with managed workers. */
public interface ManagedWorkerApi {

    /** @throws OrchestratorException when the version may not make this Camunda call. */
    CamundaActor requireCamundaCall(Caller caller, UUID versionId, String method, String path);
}
