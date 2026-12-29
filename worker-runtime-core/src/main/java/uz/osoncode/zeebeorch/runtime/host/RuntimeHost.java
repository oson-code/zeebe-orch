package uz.osoncode.zeebeorch.runtime.host;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.api.runtime.Assignment;
import uz.osoncode.zeebeorch.runtime.exception.BrokenProgramException;
import uz.osoncode.zeebeorch.runtime.exception.OrchestratorUnavailableException;
import uz.osoncode.zeebeorch.runtime.orchestrator.client.RuntimeApiClient;
import uz.osoncode.zeebeorch.runtime.sandbox.SandboxFactory;

/** Runs the versions that the orchestrator wants, and no others. */
@Slf4j
@Component
public class RuntimeHost implements DisposableBean {

    private static final Duration RETRY_BROKEN = Duration.ofMinutes(5);

    private final RuntimeApiClient orchestrator;
    private final VersionStarter starter;
    private final SandboxFactory sandboxes;
    private final Map<UUID, HostedVersion> running = new ConcurrentHashMap<>();
    private final Map<UUID, Instant> broken = new ConcurrentHashMap<>();

    public RuntimeHost(RuntimeApiClient orchestrator, VersionStarter starter, SandboxFactory sandboxes, MeterRegistry metrics) {
        this.orchestrator = orchestrator;
        this.starter = starter;
        this.sandboxes = sandboxes;
        metrics.gauge("zeebe.orch.runtime.versions", List.of(Tag.of("state", "RUNNING")), running, Map::size);
        metrics.gauge("zeebe.orch.runtime.versions", List.of(Tag.of("state", "BROKEN")), broken, Map::size);
    }

    /** While the orchestrator is away, everything goes on as it is. */
    @Scheduled(fixedDelayString = "${runtime.poll-interval:3s}")
    public void follow() {
        try {
            Map<UUID, Assignment> wanted = orchestrator.assignments(sandboxes.language()).stream().collect(Collectors.toMap(Assignment::versionId, Function.identity()));
            running.values().stream().filter(version -> version.ended() || !wanted.containsKey(version.assignment().versionId())).forEach(this::stop);
            broken.keySet().retainAll(wanted.keySet());
            // a version that is draining takes no new jobs, so there is no point in starting it
            wanted.values().stream().filter(version -> version.desiredState() == DesiredState.RUNNING && !running.containsKey(version.versionId())).forEach(this::start);
        } catch (OrchestratorUnavailableException e) {
            log.warn("cannot ask which versions to run: {}", e.getMessage());
        }
    }

    @Override
    public void destroy() {
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            running.values().forEach(version -> threads.submit(version::close));
        }
    }

    private void start(Assignment version) {
        Instant failedAt = broken.get(version.versionId());
        if (failedAt != null && failedAt.plus(RETRY_BROKEN).isAfter(Instant.now())) {
            return;
        }
        try {
            running.put(version.versionId(), starter.start(version));
            broken.remove(version.versionId());
            log.info("version started: worker={}, version={}, versionId={}", version.workerName(), version.versionNumber(), version.versionId());
        } catch (BrokenProgramException e) {
            broken.put(version.versionId(), Instant.now());
            log.error("a version cannot run: worker={}, version={}, versionId={}, reason={}", version.workerName(), version.versionNumber(), version.versionId(), e.getMessage());
        }
    }

    /** Running jobs may take long, and other versions must not wait for them. */
    private void stop(HostedVersion version) {
        running.remove(version.assignment().versionId());
        log.info("version stopping: worker={}, version={}, versionId={}", version.assignment().workerName(), version.assignment().versionNumber(), version.assignment().versionId());
        Thread.ofVirtual().name("stop-version").start(version::close);
    }
}
