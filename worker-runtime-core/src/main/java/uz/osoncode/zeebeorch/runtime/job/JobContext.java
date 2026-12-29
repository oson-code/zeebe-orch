package uz.osoncode.zeebeorch.runtime.job;

import java.util.concurrent.atomic.AtomicInteger;
import lombok.RequiredArgsConstructor;
import uz.osoncode.zeebeorch.api.runtime.Assignment;
import uz.osoncode.zeebeorch.client.Job;
import uz.osoncode.zeebeorch.runtime.exception.HostCallException;

/** One job while the code of a worker runs it. */
@RequiredArgsConstructor
public final class JobContext {

    private final Job job;
    private final Assignment version;
    private final JobLog log;
    private final AtomicInteger commands = new AtomicInteger();
    private Runnable breakOff;
    private boolean aborted;

    public Job job() {
        return job;
    }

    public Assignment version() {
        return version;
    }

    public JobLog log() {
        return log;
    }

    /** @return how many commands were sent to Camunda before. The same in every run of the same code. */
    public int nextCommand() {
        return commands.incrementAndGet();
    }

    /** Remembers how to break off the call that starts now. */
    public synchronized void started(Runnable stop) {
        breakOff = stop;
        if (aborted) {
            stop.run();
        }
    }

    public synchronized void requireRunning() {
        if (aborted) {
            throw HostCallException.harmless("Stopped", "the job was stopped");
        }
    }

    public synchronized void abort() {
        aborted = true;
        if (breakOff != null) {
            breakOff.run();
        }
    }
}
