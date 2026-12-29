package uz.osoncode.zeebeorch.zeebe.job;

import uz.osoncode.zeebeorch.ledger.model.OfferedJob;

/** Takes jobs from the pollers. */
public interface JobSink {

    /** Takes responsibility for a job. When this throws, the job is given back to Zeebe. */
    void accept(PollKey key, OfferedJob job);

    /** @return jobs of this kind that wait for a worker. */
    long backlog(PollKey key);
}
