package uz.osoncode.zeebeorch.client;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.api.worker.RegisterResponse;
import uz.osoncode.zeebeorch.api.worker.WorkerHeartbeatResponse;
import uz.osoncode.zeebeorch.transport.adapter.Subscription;

/** A running worker. Close it to finish the current jobs and leave. */
public final class JobWorker implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(JobWorker.class);
    private static final String LOST = "LOST";
    private static final Duration RETRY = Duration.ofSeconds(5);

    private final String id;
    private final Supplier<RegisterResponse> registration;
    private final WorkerCalls calls;
    private final Function<RegisterResponse.Subscription, Subscription> consumer;
    private final Map<RegisterResponse.Subscription, Subscription> subscriptions = new HashMap<>();
    private final AtomicReference<WorkerState> state = new AtomicReference<>(WorkerState.CONNECTING);
    private Thread heartbeats;
    private RegisterResponse registered;

    /** @param consumer starts receiving from a channel. */
    JobWorker(String id, Supplier<RegisterResponse> registration, WorkerCalls calls, Function<RegisterResponse.Subscription, Subscription> consumer) {
        this.id = id;
        this.registration = registration;
        this.calls = calls;
        this.consumer = consumer;
    }

    /** @return the id under which the orchestrator lists this worker. */
    public String id() {
        return id;
    }

    /** @return what the worker is doing. */
    public WorkerState state() {
        return state.get();
    }

    /**
     * Registers and starts. An unreachable orchestrator is waited for in the background.
     *
     * @throws RefusedException when the orchestrator does not accept the worker.
     */
    void open() {
        try {
            register();
        } catch (UnreachableException e) {
            log.warn("the orchestrator cannot be reached, will keep trying: worker={}, reason={}", id, e.getMessage());
        }
        heartbeats = Thread.ofVirtual().name("zeebe-orch-worker").start(this::keepAlive);
    }

    /** Takes no more jobs, waits for the current ones and tells the orchestrator. */
    @Override
    public void close() {
        if (state.getAndSet(WorkerState.STOPPED) == WorkerState.STOPPED) {
            return;
        }
        tellLeaving();
        // heartbeats go on meanwhile, so that running jobs are not taken for lost
        unsubscribe();
        heartbeats.interrupt();
        log.info("worker stopped: worker={}", id);
    }

    private void tellLeaving() {
        try {
            calls.leave(id);
        } catch (UnreachableException | RefusedException e) {
            log.warn("could not tell the orchestrator that a worker leaves: worker={}, reason={}", id, e.getMessage());
        }
    }

    private synchronized void register() {
        RegisterResponse answer = registration.get();
        if (state.get() == WorkerState.STOPPED) {
            // closed in the meantime
            tellLeaving();
            return;
        }
        registered = answer;
        subscribe();
        state.compareAndSet(WorkerState.CONNECTING, WorkerState.RUNNING);
        log.info("worker registered: worker={}, channels={}", id, registered.subscriptions().stream().map(RegisterResponse.Subscription::destination).toList());
    }

    /** Pools may have moved to another channel since the last registration. */
    private synchronized void subscribe() {
        Set<RegisterResponse.Subscription> wanted = Set.copyOf(registered.subscriptions());
        List.copyOf(subscriptions.keySet()).stream().filter(channel -> !wanted.contains(channel)).forEach(channel -> subscriptions.remove(channel).close());
        wanted.forEach(channel -> subscriptions.computeIfAbsent(channel, consumer));
    }

    private void unsubscribe() {
        List<Subscription> open;
        synchronized (this) {
            open = List.copyOf(subscriptions.values());
            subscriptions.clear();
        }
        // outside of the lock: this waits for running jobs
        open.forEach(Subscription::close);
    }

    private void keepAlive() {
        try {
            while (true) {
                Thread.sleep(registered == null ? RETRY : Duration.ofSeconds(registered.heartbeatIntervalSeconds()));
                beat();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void beat() {
        try {
            if (registered == null) {
                register();
            } else {
                follow(calls.heartbeat(id, registered.ownerEpoch()));
            }
        } catch (UnreachableException e) {
            log.warn("a worker heartbeat got no answer: worker={}, reason={}", id, e.getMessage());
        } catch (RefusedException e) {
            log.warn("a worker call was refused: worker={}, code={}, reason={}", id, e.code(), e.getMessage());
            if (e.code() == ErrorCode.FENCE_REJECT) {
                reconnect();
            }
        } catch (RuntimeException e) {
            // such as a broker that is down
            log.error("a worker could not follow the orchestrator, will try again: worker={}", id, e);
        }
    }

    private void follow(WorkerHeartbeatResponse wish) {
        switch (wish.desiredState()) {
            case RUNNING -> resume();
            case DRAINING -> drain(wish.drainReason());
            case STOPPED -> stop(wish.drainReason());
        }
    }

    private void resume() {
        if (state.compareAndSet(WorkerState.DRAINING, WorkerState.RUNNING)) {
            subscribe();
        }
    }

    private void drain(String reason) {
        if (state.compareAndSet(WorkerState.RUNNING, WorkerState.DRAINING)) {
            log.info("the orchestrator wants no more jobs done here: worker={}, reason={}", id, reason);
            // waits for running jobs, and heartbeats must go on
            Thread.ofVirtual().name("zeebe-orch-drain").start(this::unsubscribe);
        }
    }

    /** A worker that only was out of touch comes back by itself. One that a person stopped does not. */
    private void stop(String reason) {
        if (LOST.equals(reason)) {
            reconnect();
        } else if (state.getAndSet(WorkerState.STOPPED) != WorkerState.STOPPED) {
            log.info("the orchestrator stopped the worker: worker={}, reason={}", id, reason);
            unsubscribe();
        }
    }

    private void reconnect() {
        if (state.get() != WorkerState.STOPPED) {
            state.set(WorkerState.CONNECTING);
            registered = null;
        }
    }
}
