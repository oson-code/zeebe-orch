package uz.osoncode.zeebeorch.routing.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import uz.osoncode.zeebeorch.routing.enums.WorkerState;
import uz.osoncode.zeebeorch.routing.exception.IllegalTransitionException;

class WorkerLifecycleTest {

    private static final Instant NOW = Instant.parse("2026-12-29T10:00:00Z");
    private static final LifecyclePolicy POLICY = new LifecyclePolicy(Duration.ofSeconds(30), Duration.ofSeconds(90), Duration.ofMinutes(5));

    @Test
    void shouldDegradeThenDrain_whenAWorkerFallsSilent() {
        assertThat(reconcile(WorkerState.ACTIVE, 30, null, 1)).isEmpty();
        assertThat(reconcile(WorkerState.ACTIVE, 31, null, 1)).contains(WorkerState.DEGRADED);
        assertThat(reconcile(WorkerState.DEGRADED, 89, null, 1)).isEmpty();
        assertThat(reconcile(WorkerState.DEGRADED, 91, null, 1)).contains(WorkerState.DRAINING);
    }

    @Test
    void shouldDrainAWorker_thatRegisteredButNeverReported() {
        assertThat(reconcile(WorkerState.REGISTERED, 91, null, 0)).contains(WorkerState.DRAINING);
    }

    @Test
    void shouldFinishDraining_onlyWhenNothingIsInFlight() {
        assertThat(reconcile(WorkerState.DRAINING, 0, NOW.plusSeconds(60), 2)).isEmpty();
        assertThat(reconcile(WorkerState.DRAINING, 0, NOW.plusSeconds(60), 0)).contains(WorkerState.DRAINED);
    }

    @Test
    void shouldEvict_whenTheDrainDeadlinePassesWithWorkInFlight() {
        assertThat(reconcile(WorkerState.DRAINING, 0, NOW, 2)).contains(WorkerState.EVICTED);
        assertThat(reconcile(WorkerState.DRAINING, 0, NOW, 0)).contains(WorkerState.DRAINED);
    }

    @ParameterizedTest
    @EnumSource(value = WorkerState.class, names = {"DRAINED", "EVICTED"})
    void shouldLeaveFinishedWorkersAlone(WorkerState state) {
        assertThat(reconcile(state, 9999, NOW, 0)).isEmpty();
    }

    @Test
    void shouldReviveADegradedWorker_butNeverEndADrain_onHeartbeat() {
        assertThat(WorkerLifecycle.onHeartbeat(WorkerState.REGISTERED)).isEqualTo(WorkerState.ACTIVE);
        assertThat(WorkerLifecycle.onHeartbeat(WorkerState.DEGRADED)).isEqualTo(WorkerState.ACTIVE);
        assertThat(WorkerLifecycle.onHeartbeat(WorkerState.DRAINING)).isEqualTo(WorkerState.DRAINING);
    }

    @Test
    void shouldAllowOnlyTheDocumentedTransitions() {
        assertThatCode(() -> WorkerLifecycle.requireAllowed(WorkerState.ACTIVE, WorkerState.DRAINING)).doesNotThrowAnyException();
        assertThatThrownBy(() -> WorkerLifecycle.requireAllowed(WorkerState.DRAINING, WorkerState.ACTIVE)).isInstanceOf(IllegalTransitionException.class);
        assertThatThrownBy(() -> WorkerLifecycle.requireAllowed(WorkerState.EVICTED, WorkerState.ACTIVE)).isInstanceOf(IllegalTransitionException.class);
        assertThatThrownBy(() -> WorkerLifecycle.requireAllowed(WorkerState.ACTIVE, WorkerState.EVICTED)).isInstanceOf(IllegalTransitionException.class);
    }

    @Test
    void shouldKeepLeasesUsableWhileDraining_butNotAfterEviction() {
        assertThat(WorkerState.DRAINING.dispatchable()).isFalse();
        assertThat(WorkerState.DRAINING.mayUseLeases()).isTrue();
        assertThat(WorkerState.EVICTED.mayUseLeases()).isFalse();
    }

    private static Optional<WorkerState> reconcile(WorkerState state, int silentSeconds, Instant drainDeadline, long inFlight) {
        return WorkerLifecycle.reconcile(new WorkerSnapshot(state, NOW.minusSeconds(silentSeconds), drainDeadline, inFlight), POLICY, NOW);
    }
}
