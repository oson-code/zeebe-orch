package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/** How long to wait before trying again: twice as long each time, up to a minute, with some randomness. */
final class Backoff {

    private static final long FIRST_MILLIS = 250;
    private static final long LONGEST_MILLIS = 60_000;
    private static final int MOST_DOUBLINGS = 10;

    private Backoff() {
    }

    static Duration after(int attempts) {
        long limit = Math.min(LONGEST_MILLIS, FIRST_MILLIS << Math.min(attempts, MOST_DOUBLINGS));
        return Duration.ofMillis(limit / 2 + ThreadLocalRandom.current().nextLong(limit / 2));
    }
}
