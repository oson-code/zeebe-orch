package uz.osoncode.zeebeorch.zeebe.job;

import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;
import uz.osoncode.zeebeorch.ledger.model.OfferedJob;

/** Hands out jobs of one Camunda environment. */
public interface JobSource {

    /** Waits up to one long poll for jobs. */
    List<OfferedJob> poll(PollKey key, PollSpec spec, int max);

    /**
     * Opens a stream of pushed jobs.
     *
     * @param onEnd called once when the stream ends for any reason.
     * @return closes the stream.
     */
    AutoCloseable stream(PollKey key, PollSpec spec, Consumer<OfferedJob> onJob, Runnable onEnd);

    /**
     * Gives a job back with its retries unchanged.
     *
     * @param pause how long Zeebe waits before offering it again.
     */
    void handBack(OfferedJob job, String reason, Duration pause);

    /** Stops a job with an incident, for a person to look at. */
    void raiseIncident(OfferedJob job, String reason);
}
