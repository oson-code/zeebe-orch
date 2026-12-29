package uz.osoncode.zeebeorch.runtime.scala.build;

import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;
import uz.osoncode.zeebeorch.api.runtime.BuildResult;
import uz.osoncode.zeebeorch.api.runtime.BuildTask;
import uz.osoncode.zeebeorch.api.runtime.ClaimBuildRequest;
import uz.osoncode.zeebeorch.runtime.exception.BrokenProgramException;
import uz.osoncode.zeebeorch.runtime.exception.OrchestratorUnavailableException;
import uz.osoncode.zeebeorch.runtime.orchestrator.client.RuntimeApiClient;
import uz.osoncode.zeebeorch.runtime.scala.exception.LibraryException;
import uz.osoncode.zeebeorch.runtime.scala.exception.SandboxUnavailableException;
import uz.osoncode.zeebeorch.runtime.scala.library.Library;
import uz.osoncode.zeebeorch.runtime.scala.library.LibraryFetcher;
import uz.osoncode.zeebeorch.runtime.scala.library.ScalaArtifact;
import uz.osoncode.zeebeorch.runtime.scala.sandbox.GuestPrograms;

/** Compiles what waits to be compiled, one after the other. */
@Slf4j
@Component
@RequiredArgsConstructor
public class BuildRunner {

    private final RuntimeApiClient orchestrator;
    private final LibraryFetcher fetcher;
    private final ScalaCompiler compiler;
    private final GuestPrograms programs;
    private final String builderId = MessageFormat.format("scala-{0}", UUID.randomUUID());

    @Scheduled(fixedDelayString = "${runtime.build-interval:1s}")
    public void buildWaiting() throws InterruptedException {
        if (!programs.available()) {
            return;
        }
        try {
            Optional<BuildTask> task = orchestrator.claimBuild(new ClaimBuildRequest(builderId, WorkerLanguage.SCALA));
            while (task.isPresent()) {
                build(task.get());
                task = orchestrator.claimBuild(new ClaimBuildRequest(builderId, WorkerLanguage.SCALA));
            }
        } catch (OrchestratorUnavailableException e) {
            log.warn("cannot fetch or hand in a build: {}", e.getMessage());
        }
    }

    private void build(BuildTask task) throws InterruptedException {
        long start = System.nanoTime();
        ScalaCompiler.Compiled result = compile(task);
        orchestrator.finishBuild(task.versionId(), new BuildResult(builderId, result.artifact(), result.log()));
        log.info("build finished: versionId={}, result={}, ms={}", task.versionId(), result.artifact() == null ? "FAILED" : "READY", Duration.ofNanos(System.nanoTime() - start).toMillis());
    }

    private static ScalaCompiler.Compiled withLibraries(ScalaCompiler.Compiled compiled, List<Library> libraries) {
        String log = libraries.isEmpty() ? compiled.log() : MessageFormat.format("Libraries: {0}\n{1}", libraries.stream().map(Library::name).collect(Collectors.joining(", ")), compiled.log());
        return new ScalaCompiler.Compiled(compiled.artifact() == null ? null : new ScalaArtifact(compiled.artifact(), libraries).toBytes(), log);
    }

    private ScalaCompiler.Compiled compile(BuildTask task) throws InterruptedException {
        try {
            List<Library> libraries = fetcher.fetch(task.libraries());
            return withLibraries(compiler.compile(task.sourceCode(), libraries), libraries);
        } catch (LibraryException e) {
            return new ScalaCompiler.Compiled(null, e.getMessage());
        } catch (BrokenProgramException | SandboxUnavailableException e) {
            log.error("the compiler cannot run: {}", e.getMessage());
            return new ScalaCompiler.Compiled(null, "The compiler could not be started. Build the version again when the sandbox runs.");
        }
    }
}
