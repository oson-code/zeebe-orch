package uz.osoncode.zeebeorch.runtime.host;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;
import uz.osoncode.zeebeorch.api.runtime.Assignment;
import uz.osoncode.zeebeorch.api.runtime.VersionLimits;
import uz.osoncode.zeebeorch.client.JobWorker;
import uz.osoncode.zeebeorch.client.WorkerState;
import uz.osoncode.zeebeorch.runtime.exception.BrokenProgramException;
import uz.osoncode.zeebeorch.runtime.exception.OrchestratorUnavailableException;
import uz.osoncode.zeebeorch.runtime.orchestrator.client.RuntimeApiClient;
import uz.osoncode.zeebeorch.runtime.sandbox.Sandbox;
import uz.osoncode.zeebeorch.runtime.sandbox.SandboxFactory;

class RuntimeHostTest {

    private final RuntimeApiClient orchestrator = mock();
    private final VersionStarter starter = mock();
    private final SandboxFactory sandboxes = mock();
    private final JobWorker worker = mock();
    private final Sandbox sandbox = mock();
    private final Assignment assignment = assignment(DesiredState.RUNNING);
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    private final RuntimeHost host = new RuntimeHost(orchestrator, starter, sandboxes, metrics);

    @BeforeEach
    void prepare() {
        when(starter.start(any())).thenReturn(new HostedVersion(assignment, sandbox, worker));
        when(worker.state()).thenReturn(WorkerState.RUNNING);
    }

    @Test
    void shouldStartAVersionOnce_whileItIsWanted() {
        wanted(assignment);

        host.follow();
        host.follow();

        verify(starter).start(assignment);
        assertThat(running()).isEqualTo(1);
    }

    @Test
    void shouldStopAVersion_whenItIsNotWantedAnyMore() {
        wanted(assignment);
        host.follow();
        wanted();

        host.follow();

        verify(worker, timeout(2_000)).close();
        verify(sandbox, timeout(2_000)).close();
        assertThat(running()).isZero();
    }

    @Test
    void shouldGoOn_whileTheOrchestratorIsAway() {
        wanted(assignment);
        host.follow();
        when(orchestrator.assignments(any())).thenThrow(new OrchestratorUnavailableException("down", null));

        host.follow();

        verify(worker, never()).close();
        assertThat(running()).isEqualTo(1);
    }

    @Test
    void shouldNotStartADrainingVersion_becauseItGetsNoNewJobs() {
        wanted(assignment(DesiredState.DRAINING));

        host.follow();

        verify(starter, never()).start(any());
    }

    @Test
    void shouldWaitBeforeTryingAgain_whenTheCodeIsBroken() {
        wanted(assignment);
        when(starter.start(any())).thenThrow(new BrokenProgramException("syntax error"));

        host.follow();
        host.follow();

        verify(starter).start(assignment);
        assertThat(running()).isZero();
    }

    @Test
    void shouldStartAgain_whenTheOrchestratorEndedTheWorker() {
        wanted(assignment);
        host.follow();
        when(worker.state()).thenReturn(WorkerState.STOPPED);

        host.follow();

        verify(starter, times(2)).start(assignment);
    }

    private void wanted(Assignment... assignments) {
        // doReturn, because the client may already be set to fail
        doReturn(List.of(assignments)).when(orchestrator).assignments(any());
    }

    private double running() {
        return metrics.get("zeebe.orch.runtime.versions").tag("state", "RUNNING").gauge().value();
    }

    private static Assignment assignment(DesiredState state) {
        return new Assignment(new UUID(0, 1), new UUID(0, 2), "worker", 1, "default", "<default>", "pay", WorkerLanguage.JAVASCRIPT, "redis", "d", "g", state, VersionLimits.DEFAULTS, List.of(), List.of());
    }
}
