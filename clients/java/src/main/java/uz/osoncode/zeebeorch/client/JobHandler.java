package uz.osoncode.zeebeorch.client;

/** Does the work of a job. */
@FunctionalInterface
public interface JobHandler {

    /**
     * Works on one job. It may take as long as it needs: the client keeps the job reserved meanwhile.
     *
     * <p>The thread is interrupted when the work became pointless, because the process was cancelled or the job was given
     * to someone else.
     *
     * @param job the job.
     * @return the answer, such as {@link Answer#complete()}. Null counts as that too. {@link Answer#later()} says that
     *         another thread will answer.
     * @throws BpmnError to end the job in an error event of the process.
     * @throws Exception for a technical failure. It uses up one of the retries set in the process, so put calls that must
     *                   not be repeated into {@link Job#once}.
     */
    Answer handle(Job job) throws Exception;
}
