package uz.osoncode.zeebeorch.routing.lifecycle;

import java.text.MessageFormat;
import java.time.Instant;
import java.util.Optional;
import uz.osoncode.zeebeorch.routing.enums.WorkerState;
import uz.osoncode.zeebeorch.routing.exception.IllegalTransitionException;

/** The worker state machine. Pure: it decides, and the caller stores. */
public final class WorkerLifecycle {

    private WorkerLifecycle() {
    }

    /**
     * Checks a wanted change.
     *
     * @throws IllegalTransitionException when the lifecycle does not allow it.
     */
    public static void requireAllowed(WorkerState from, WorkerState to) {
        if (!from.next().contains(to)) {
            throw new IllegalTransitionException(MessageFormat.format("a worker cannot change from {0} to {1}", from, to));
        }
    }

    /** @return the state after a heartbeat. A heartbeat never ends a drain. */
    public static WorkerState onHeartbeat(WorkerState state) {
        return state == WorkerState.REGISTERED || state == WorkerState.DEGRADED ? WorkerState.ACTIVE : state;
    }

    /**
     * Works out what time alone has changed.
     *
     * @return the next state, or empty when nothing changes.
     */
    public static Optional<WorkerState> reconcile(WorkerSnapshot worker, LifecyclePolicy policy, Instant now) {
        return switch (worker.state()) {
            case REGISTERED -> silentFor(worker, policy.lostAfter(), now) ? Optional.of(WorkerState.DRAINING) : Optional.empty();
            case ACTIVE -> silentFor(worker, policy.degradedAfter(), now) ? Optional.of(WorkerState.DEGRADED) : Optional.empty();
            case DEGRADED -> silentFor(worker, policy.lostAfter(), now) ? Optional.of(WorkerState.DRAINING) : Optional.empty();
            case DRAINING -> draining(worker, now);
            case DRAINED, EVICTED -> Optional.empty();
        };
    }

    private static Optional<WorkerState> draining(WorkerSnapshot worker, Instant now) {
        if (worker.inFlight() == 0) {
            return Optional.of(WorkerState.DRAINED);
        }
        return worker.drainDeadline() != null && !now.isBefore(worker.drainDeadline()) ? Optional.of(WorkerState.EVICTED) : Optional.empty();
    }

    private static boolean silentFor(WorkerSnapshot worker, java.time.Duration limit, Instant now) {
        return worker.lastHeartbeatAt().plus(limit).isBefore(now);
    }
}
