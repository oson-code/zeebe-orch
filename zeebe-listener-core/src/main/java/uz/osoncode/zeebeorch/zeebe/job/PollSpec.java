package uz.osoncode.zeebeorch.zeebe.job;

import java.time.Duration;
import java.util.List;

/**
 * How to ask.
 *
 * @param lock           how long Zeebe locks a job for us. It is extended while the job runs.
 * @param fetchVariables variables to fetch; empty for all.
 * @param stream         whether to let Zeebe push jobs as well. Pushed jobs ignore priority.
 */
public record PollSpec(Duration lock, List<String> fetchVariables, boolean stream) {

    public PollSpec {
        fetchVariables = List.copyOf(fetchVariables);
    }
}
