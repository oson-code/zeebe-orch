package uz.osoncode.zeebeorch.runtime.host;

import uz.osoncode.zeebeorch.api.runtime.Assignment;
import uz.osoncode.zeebeorch.client.JobWorker;
import uz.osoncode.zeebeorch.client.WorkerState;
import uz.osoncode.zeebeorch.runtime.sandbox.Sandbox;

/** A version that runs here. */
public record HostedVersion(Assignment assignment, Sandbox sandbox, JobWorker worker) {

    /** @return whether the orchestrator ended it, for example because someone evicted the worker. */
    boolean ended() {
        return worker.state() == WorkerState.STOPPED;
    }

    /** Finishes the running jobs first. */
    void close() {
        worker.close();
        sandbox.close();
    }
}
