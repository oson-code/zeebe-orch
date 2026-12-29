package uz.osoncode.zeebeorch.client;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Repeats calls that got no answer. The orchestrator recognises repeated lease calls, so repeating them is safe. */
final class Patience {

    private static final Logger log = LoggerFactory.getLogger(Patience.class);
    private static final long FIRST_PAUSE_MILLIS = 200;
    private static final long LONGEST_PAUSE_MILLIS = 15_000;

    private Patience() {
    }

    /**
     * Calls until there is an answer.
     *
     * @param worthwhile asked before every repetition.
     * @throws UnreachableException when it is no longer worthwhile.
     * @throws RefusedException     when the orchestrator says no.
     */
    static <T> T call(String what, BooleanSupplier worthwhile, Supplier<T> call) {
        long pause = FIRST_PAUSE_MILLIS;
        while (true) {
            try {
                return call.get();
            } catch (UnreachableException e) {
                if (Thread.currentThread().isInterrupted() || !worthwhile.getAsBoolean()) {
                    throw e;
                }
                log.warn("no answer from the orchestrator, will try again: call={}, pauseMs={}, reason={}", what, pause, e.getMessage());
                sleep(pause, e);
                pause = Math.min(LONGEST_PAUSE_MILLIS, pause * 2);
            }
        }
    }

    private static void sleep(long millis, UnreachableException failure) {
        try {
            Thread.sleep(millis / 2 + ThreadLocalRandom.current().nextLong(millis / 2 + 1));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw failure;
        }
    }
}
