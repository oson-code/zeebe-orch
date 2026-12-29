package uz.osoncode.zeebeorch.runtime.scala.library;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uz.osoncode.zeebeorch.runtime.scala.config.LibraryProperties;
import uz.osoncode.zeebeorch.runtime.scala.exception.LibraryException;

class LibraryFetcherTest {

    private static final int MB = 1024 * 1024;

    @TempDir
    private Path folder;
    private LocalRepository repository;
    private LibraryFetcher fetcher;

    @BeforeEach
    void prepare() {
        repository = new LocalRepository(folder);
        fetcher = fetcher(repository.uri());
    }

    @Test
    void shouldBringEverythingTheLibrariesNeed_exceptWhatEveryWorkerHas() throws Exception {
        repository.with("org.shapes:shapes_3:1.0.0", "org.scala-lang:scala3-library_3:3.3.1", "com.lihaoyi:upickle_3:3.0.0", "org.shapes:base:2.0").with("org.shapes:base:2.0").with("org.colours:colours:1.0-jre");

        List<Library> libraries = fetcher.fetch(Map.of("org.shapes::shapes", "1.0.0", "org.colours:colours", "1.0-jre"));

        assertThat(libraries).extracting(Library::name).containsExactlyInAnyOrder("shapes_3-1.0.0.jar", "base-2.0.jar", "colours-1.0-jre.jar");
        assertThat(libraries).filteredOn(library -> library.name().equals("base-2.0.jar")).singleElement().satisfies(base -> {
            assertThat(base.content()).asString(StandardCharsets.UTF_8).isEqualTo("org.shapes:base:2.0");
            assertThat(base.checksum()).matches("[0-9a-f]{64}");
        });
    }

    @Test
    void shouldKeepTheChosenVersion_whenAnotherLibraryAsksForANewerOne() throws Exception {
        repository.with("org.shapes:shapes:1.0", "org.shapes:base:2.0").with("org.shapes:base:2.0").with("org.shapes:base:1.5");

        assertThat(fetcher.fetch(Map.of("org.shapes:shapes", "1.0", "org.shapes:base", "1.5"))).extracting(Library::name).containsExactlyInAnyOrder("shapes-1.0.jar", "base-1.5.jar");
    }

    @Test
    void shouldFetchNothing_whenNothingIsWanted() throws Exception {
        assertThat(fetcher(URI.create("http://localhost:1")).fetch(Map.of())).isEmpty();
    }

    @Test
    void shouldNameTheLibrary_whenItDoesNotExist() {
        assertThatThrownBy(() -> fetcher.fetch(Map.of("org.shapes::shapes", "9.9.9"))).isInstanceOf(LibraryException.class).hasMessageContaining("org.shapes:shapes_3:9.9.9")
                .hasMessageNotContaining(Path.of(System.getProperty("java.io.tmpdir"), "libraries").toString());
    }

    @Test
    void shouldRefuse_whenTheLibrariesAreTooLarge() throws Exception {
        repository.with("org.shapes:shapes:1.0", new byte[MB + 1], "org.shapes:base:2.0").with("org.shapes:base:2.0", new byte[MB]);

        assertThatThrownBy(() -> fetcher.fetch(Map.of("org.shapes:shapes", "1.0"))).isInstanceOf(LibraryException.class).hasMessageContaining("have 3 MB together. Up to 2 MB");
    }

    @ParameterizedTest
    @ValueSource(strings = {"com.lihaoyi::upickle", "com.lihaoyi:upickle_3", "org.scala-lang:scala-library"})
    void shouldRefuse_whatEveryWorkerHasAlready(String name) {
        assertThatThrownBy(() -> fetcher.fetch(Map.of(name, "3.0.0"))).isInstanceOf(LibraryException.class).hasMessageContaining("already");
    }

    @Test
    void shouldRefuse_whenOneLibraryHasTwoVersions() {
        assertThatThrownBy(() -> fetcher.fetch(Map.of("org.shapes::shapes", "1.0.0", "org.shapes:shapes_3", "1.0.1"))).isInstanceOf(LibraryException.class).hasMessageContaining("twice");
    }

    @Test
    void shouldLeaveNoFilesBehind() throws Exception {
        repository.with("org.shapes:shapes:1.0");
        List<Path> before = downloads();

        fetcher.fetch(Map.of("org.shapes:shapes", "1.0"));

        assertThat(downloads()).isEqualTo(before);
    }

    /** A new version of upickle or Scala may bring other parts along. */
    @Test
    void shouldKnowEverythingThatWorkersHave() throws IOException {
        try (Stream<Path> files = Files.list(Path.of("..", "guest", "target", "libraries"))) {
            assertThat(files.map(file -> file.getFileName().toString().replaceFirst("-[0-9][^_]*[.]jar$", ""))).containsExactlyInAnyOrderElementsOf(GuestLibraries.ALL.stream().map(GuestLibraries.Artifact::name).toList());
        }
    }

    private static List<Path> downloads() throws IOException {
        try (Stream<Path> files = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            return files.filter(file -> file.getFileName().toString().startsWith("libraries")).toList();
        }
    }

    private static LibraryFetcher fetcher(URI repository) {
        return new LibraryFetcher(new LibraryProperties(repository, "", "", Duration.ofSeconds(20), 2));
    }
}
