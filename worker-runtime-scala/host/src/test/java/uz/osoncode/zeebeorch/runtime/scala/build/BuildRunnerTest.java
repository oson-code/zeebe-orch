package uz.osoncode.zeebeorch.runtime.scala.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;
import uz.osoncode.zeebeorch.api.runtime.BuildResult;
import uz.osoncode.zeebeorch.api.runtime.BuildTask;
import uz.osoncode.zeebeorch.runtime.orchestrator.client.RuntimeApiClient;
import uz.osoncode.zeebeorch.runtime.scala.exception.LibraryException;
import uz.osoncode.zeebeorch.runtime.scala.library.Library;
import uz.osoncode.zeebeorch.runtime.scala.library.LibraryFetcher;
import uz.osoncode.zeebeorch.runtime.scala.library.ScalaArtifact;
import uz.osoncode.zeebeorch.runtime.scala.sandbox.GuestPrograms;

class BuildRunnerTest {

    private static final UUID VERSION = new UUID(0, 1);
    private static final Map<String, String> WANTED = Map.of("org.shapes::shapes", "1.0.0");
    private static final Library SHAPES = new Library("shapes_3-1.0.0.jar", "c", new byte[] {5});

    private final RuntimeApiClient orchestrator = mock();
    private final LibraryFetcher fetcher = mock();
    private final ScalaCompiler compiler = mock();
    private final GuestPrograms programs = mock();
    private final BuildRunner runner = new BuildRunner(orchestrator, fetcher, compiler, programs);

    @BeforeEach
    void prepare() {
        when(programs.available()).thenReturn(true);
        when(orchestrator.claimBuild(any())).thenReturn(Optional.of(new BuildTask(VERSION, WorkerLanguage.SCALA, "code", WANTED)), Optional.empty());
    }

    @Test
    void shouldHandInTheWorkerWithItsLibraries_whenItCompiles() throws InterruptedException {
        when(fetcher.fetch(WANTED)).thenReturn(List.of(SHAPES));
        when(compiler.compile("code", List.of(SHAPES))).thenReturn(new ScalaCompiler.Compiled(new byte[] {7}, "1 warning"));

        runner.buildWaiting();

        BuildResult result = result();
        assertThat(result.log()).isEqualTo("Libraries: shapes_3-1.0.0.jar\n1 warning");
        ScalaArtifact artifact = ScalaArtifact.of(result.artifact());
        assertThat(artifact.worker()).containsExactly(7);
        assertThat(artifact.libraries()).singleElement().satisfies(library -> assertThat(library.content()).containsExactly(5));
    }

    @Test
    void shouldHandInTheMessages_whenTheCodeIsWrong() throws InterruptedException {
        when(fetcher.fetch(WANTED)).thenReturn(List.of());
        when(compiler.compile("code", List.of())).thenReturn(new ScalaCompiler.Compiled(null, "1 error"));

        runner.buildWaiting();

        assertThat(result().artifact()).isNull();
        assertThat(result().log()).isEqualTo("1 error");
    }

    @Test
    void shouldSayWhy_whenALibraryCannotBeHad() throws InterruptedException {
        when(fetcher.fetch(WANTED)).thenThrow(new LibraryException("there is no such library"));

        runner.buildWaiting();

        assertThat(result().artifact()).isNull();
        assertThat(result().log()).isEqualTo("there is no such library");
        verifyNoInteractions(compiler);
    }

    private BuildResult result() {
        ArgumentCaptor<BuildResult> result = ArgumentCaptor.forClass(BuildResult.class);
        verify(orchestrator).finishBuild(eq(VERSION), result.capture());
        return result.getValue();
    }
}
