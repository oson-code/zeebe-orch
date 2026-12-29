package uz.osoncode.zeebeorch.sandbox;

import java.time.Duration;

/** Watches the processor time of a guest program and reports when one job used too much. */
final class CpuWatch implements AutoCloseable {

    private static final Duration PAUSE = Duration.ofMillis(100);

    private final ProcessHandle program;
    private final Thread thread;
    private volatile Duration end;

    CpuWatch(ProcessHandle program, Duration limit, Runnable onTooMuch) {
        this.program = program;
        this.end = limit;
        this.thread = Thread.ofVirtual().name("cpu-watch").start(() -> watch(onTooMuch));
    }

    /** Starts to count again with this limit. What a program does between jobs counts too. */
    void restart(Duration limit) {
        end = used().plus(limit);
    }

    @Override
    public void close() {
        thread.interrupt();
    }

    private void watch(Runnable onTooMuch) {
        try {
            while (program.isAlive()) {
                Thread.sleep(PAUSE);
                if (used().compareTo(end) > 0) {
                    onTooMuch.run();
                    return;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private Duration used() {
        return program.info().totalCpuDuration().orElse(Duration.ZERO);
    }
}
