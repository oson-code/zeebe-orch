package uz.osoncode.zeebeorch.orchestrator.feature.worker.api;

import java.util.Map;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.api.worker.RegisterResponse;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolRequest;
import uz.osoncode.zeebeorch.routing.model.RouteKey;

/** What other features may do with workers. */
public interface WorkerApi {

    /**
     * Checks that a worker belongs to the caller and may still use leases, and keeps it from being evicted until the
     * transaction ends.
     *
     * @return what the worker should do.
     * @throws OrchestratorException when it may not.
     */
    DesiredState requireUsable(Caller caller, String workerId);

    /**
     * Checks that a worker belongs to the caller, whatever its state, and keeps it from being evicted until the
     * transaction ends.
     *
     * @throws OrchestratorException when it does not.
     */
    void requireOwned(Caller caller, String workerId);

    /** Registers a worker of a managed version. */
    RegisterResponse registerManaged(Caller caller, String workerId, PoolRequest pool, Map<String, String> metadata);

    /** @return a channel name for a job type that every broker accepts. */
    String channelName(RouteKey key, String variant);

    /** Applies what time alone has changed: late, lost and drained workers. */
    void reconcile();

    /** Forgets workers that left long ago. */
    int deleteFinished();
}
