package uz.osoncode.zeebeorch.orchestrator.common.util;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;

/** Does work for several systems side by side, so that one that hangs holds up only its own work. */
@Slf4j
public final class Lanes implements AutoCloseable {

    private final Set<String> busy = ConcurrentHashMap.newKeySet();
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();

    /** @return systems whose earlier work is not done yet. Fetch no more work for them. */
    public Set<String> busy() {
        return Set.copyOf(busy);
    }

    /**
     * Starts the work and returns at once.
     *
     * @param laneOf names the system that a piece of work is for.
     * @param step   does all the work for one system.
     * @param done   raised whenever a system can take more.
     */
    public <T> void start(List<T> work, Function<T, String> laneOf, Consumer<List<T>> step, Signal done) {
        work.stream().collect(Collectors.groupingBy(laneOf)).forEach((lane, items) -> {
            busy.add(lane);
            threads.submit(() -> run(lane, items, step, done));
        });
    }

    private <T> void run(String lane, List<T> items, Consumer<List<T>> step, Signal done) {
        try {
            step.accept(items);
        } catch (RuntimeException | Error e) {
            log.error("background work for {} failed, it goes on", lane, e);
        } finally {
            busy.remove(lane);
            done.raise();
        }
    }

    /** Waits for the work that has begun. */
    @Override
    public void close() {
        threads.close();
    }
}
