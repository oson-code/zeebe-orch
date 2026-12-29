package uz.osoncode.zeebeorch.orchestrator.common.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(20)
class LanesTest {

    private final Signal done = new Signal();

    @Test
    void shouldFinishOtherWork_whileOneSystemHangs() throws InterruptedException {
        CountDownLatch hanging = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        try (Lanes lanes = new Lanes()) {
            lanes.start(List.of("kafka", "redis"), Function.identity(), items -> {
                if (items.contains("kafka")) {
                    waitFor(hanging);
                } else {
                    finished.countDown();
                }
            }, done);

            assertThat(finished.await(10, TimeUnit.SECONDS)).isTrue();
            waitUntilBusy(lanes, Set.of("kafka"));
            hanging.countDown();
            waitUntilBusy(lanes, Set.of());
        }
    }

    @Test
    void shouldTakeMoreWork_afterAFailure() throws InterruptedException {
        try (Lanes lanes = new Lanes()) {
            lanes.start(List.of("kafka"), Function.identity(), items -> {
                throw new NoClassDefFoundError("a/missing/Library");
            }, done);

            waitUntilBusy(lanes, Set.of());
        }
    }

    private void waitUntilBusy(Lanes lanes, Set<String> expected) throws InterruptedException {
        while (!lanes.busy().equals(expected)) {
            done.await(50);
        }
    }

    private static void waitFor(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
