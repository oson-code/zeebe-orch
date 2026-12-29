package uz.osoncode.zeebeorch.runtime.job.operation;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.runtime.job.HostOperation;
import uz.osoncode.zeebeorch.runtime.job.JobContext;

/** Waits. This counts towards the time limit of the job. */
@Component
public class SleepOperation implements HostOperation {

    @Override
    public String name() {
        return "sleep";
    }

    @Override
    public Object run(JobContext context, JsonNode arguments) {
        CountDownLatch stopped = new CountDownLatch(1);
        context.started(stopped::countDown);
        try {
            stopped.await(Math.max(0, arguments.path("ms").asLong(0)), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        context.requireRunning();
        return null;
    }
}
