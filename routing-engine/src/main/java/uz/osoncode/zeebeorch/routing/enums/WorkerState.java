package uz.osoncode.zeebeorch.routing.enums;

import java.util.Set;

/** The life of a worker: REGISTERED, ACTIVE and DEGRADED, DRAINING, DRAINED, EVICTED. */
public enum WorkerState {
    /** Known, but not yet heard from. */
    REGISTERED(true),
    /** Sending heartbeats. */
    ACTIVE(true),
    /** Heartbeats are late. Still receives work, because the broker shares it among the pool. */
    DEGRADED(true),
    /** Gets no new work and finishes what it has. */
    DRAINING(false),
    /** Finished everything. */
    DRAINED(false),
    /** Fenced off. Its answers are refused. */
    EVICTED(false);

    private final boolean dispatchable;

    WorkerState(boolean dispatchable) {
        this.dispatchable = dispatchable;
    }

    /** @return whether a pool with such a worker may receive new work. A new worker is included, or a new pool would never start. */
    public boolean dispatchable() {
        return dispatchable;
    }

    /** @return whether the worker may still claim, heartbeat and answer. */
    public boolean mayUseLeases() {
        return this != EVICTED;
    }

    /** @return the states this one may change to. */
    public Set<WorkerState> next() {
        return switch (this) {
            case REGISTERED -> Set.of(ACTIVE, DRAINING);
            case ACTIVE -> Set.of(DEGRADED, DRAINING);
            case DEGRADED -> Set.of(ACTIVE, DRAINING);
            case DRAINING -> Set.of(DRAINED, EVICTED);
            case DRAINED -> Set.of(EVICTED);
            case EVICTED -> Set.of();
        };
    }
}
