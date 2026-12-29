package uz.osoncode.zeebeorch.runtime.sandbox;

import io.opentelemetry.context.Context;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.MDC;
import uz.osoncode.zeebeorch.runtime.enums.KillReason;
import uz.osoncode.zeebeorch.runtime.exception.SandboxKilledException;

/** Runs the code of a job on a normal thread of its own, so that waiting for it can end at any time. */
public final class LimitedRun {

    private LimitedRun() {
    }

    /**
     * Waits for the work. Afterwards the caller has to stop whatever may still be running.
     *
     * @param name  names the thread.
     * @param limit how long to wait.
     * @throws SandboxKilledException when it takes longer.
     * @throws InterruptedException   when the caller was interrupted.
     */
    public static <T> T run(String name, Duration limit, Callable<T> work) throws InterruptedException {
        FutureTask<T> task = new FutureTask<>(inheriting(work));
        Thread thread = Thread.ofPlatform().name(name).daemon().start(task);
        try {
            return task.get(limit.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new SandboxKilledException(KillReason.TIME, MessageFormat.format("it ran longer than {0} seconds", String.valueOf(limit.toSeconds())));
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Error broken) {
                throw broken;
            }
            throw e.getCause() instanceof RuntimeException cause ? cause : new IllegalStateException(e.getCause());
        } finally {
            thread.interrupt();
        }
    }

    /** What the work logs and calls belongs to the job and the trace of the caller. */
    private static <T> Callable<T> inheriting(Callable<T> work) {
        Map<String, String> names = MDC.getCopyOfContextMap();
        return Context.current().wrap(() -> {
            if (names != null) {
                MDC.setContextMap(names);
            }
            return work.call();
        });
    }
}
