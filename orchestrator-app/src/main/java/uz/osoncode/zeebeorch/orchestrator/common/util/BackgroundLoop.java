package uz.osoncode.zeebeorch.orchestrator.common.util;

import java.time.Duration;
import java.util.function.IntSupplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;

/**
 * Runs a step again and again on its own thread. While the step finds work it runs without pause; otherwise it waits
 * for the idle time or a signal.
 */
@Slf4j
public final class BackgroundLoop implements SmartLifecycle {

    private static final long ERROR_PAUSE_MILLIS = 1000;

    private final String name;
    private final Duration idle;
    private final int phase;
    private final IntSupplier step;
    private final Signal signal;
    private volatile boolean running;
    private Thread thread;

    /**
     * @param phase loops with a higher number start later and stop earlier.
     * @param signal wakes the loop before the idle time is over.
     * @param step   does some work and returns how much it found.
     */
    public BackgroundLoop(String name, Duration idle, int phase, Signal signal, IntSupplier step) {
        this.name = name;
        this.idle = idle;
        this.phase = phase;
        this.signal = signal;
        this.step = step;
    }

    @Override
    public void start() {
        running = true;
        thread = Thread.ofPlatform().name(name).daemon().start(this::runUntilStopped);
    }

    @Override
    public void stop() {
        running = false;
        signal.raise();
        try {
            thread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return phase;
    }

    private void runUntilStopped() {
        while (running) {
            try {
                if (step.getAsInt() == 0) {
                    waitFor(idle.toMillis());
                }
            } catch (RuntimeException | Error e) {
                log.error("background task {} failed, it goes on", name, e);
                waitFor(ERROR_PAUSE_MILLIS);
            }
        }
    }

    private void waitFor(long millis) {
        try {
            signal.await(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            running = false;
        }
    }
}
