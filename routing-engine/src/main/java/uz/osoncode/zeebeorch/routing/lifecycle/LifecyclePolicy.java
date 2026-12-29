package uz.osoncode.zeebeorch.routing.lifecycle;

import java.time.Duration;

/**
 * When a silent worker changes state.
 *
 * @param degradedAfter silence after which a worker counts as degraded.
 * @param lostAfter     silence after which a worker is drained as lost.
 * @param lostDrain     how long a lost worker keeps its leases before it is evicted.
 */
public record LifecyclePolicy(Duration degradedAfter, Duration lostAfter, Duration lostDrain) {

    public LifecyclePolicy {
        if (degradedAfter.compareTo(lostAfter) >= 0) {
            throw new IllegalArgumentException("a worker must be degraded before it is lost");
        }
    }
}
