package uz.osoncode.zeebeorch.runtime.sandbox;

/** Runs the code of one version. Jobs run side by side, and none can see another. */
public interface Sandbox extends AutoCloseable {

    /**
     * Runs the code for one job and waits for it.
     *
     * @param input what the code gets.
     * @param calls the code's only way to the outside.
     * @return the answer as JSON, see {@link uz.osoncode.zeebeorch.runtime.job.GuestAnswers}.
     * @throws SandboxKilledException when the code broke a limit and was stopped.
     * @throws InterruptedException   when the job was cancelled. The code is stopped before this is thrown.
     */
    String run(GuestInput input, HostCalls calls) throws InterruptedException;

    /** Frees everything. Nothing runs any more when this is called. */
    @Override
    void close();
}
