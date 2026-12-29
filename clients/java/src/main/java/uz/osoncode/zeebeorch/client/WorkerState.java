package uz.osoncode.zeebeorch.client;

/** What a worker is doing. */
public enum WorkerState {
    /** Not registered yet, because the orchestrator cannot be reached. It keeps trying. */
    CONNECTING,
    /** Takes jobs. */
    RUNNING,
    /** Finishes its jobs and takes no new ones. */
    DRAINING,
    /** Takes no jobs any more. */
    STOPPED
}
