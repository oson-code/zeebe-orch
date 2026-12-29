package uz.osoncode.zeebeorch.runtime.scala.library;

import coursierapi.Cache;
import coursierapi.Credentials;
import coursierapi.Dependency;
import coursierapi.Fetch;
import coursierapi.MavenRepository;
import coursierapi.Module;
import coursierapi.ResolutionParams;
import coursierapi.error.CoursierError;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.FileSystemUtils;
import org.springframework.util.StringUtils;
import uz.osoncode.zeebeorch.runtime.exception.SandboxKilledException;
import uz.osoncode.zeebeorch.runtime.sandbox.LimitedRun;
import uz.osoncode.zeebeorch.runtime.scala.config.LibraryProperties;
import uz.osoncode.zeebeorch.runtime.scala.exception.LibraryException;

/** Downloads libraries with everything they need themselves. Their code never runs here, only in the sandbox. */
@Component
@RequiredArgsConstructor
public class LibraryFetcher {

    private static final String SCALA_SEPARATOR = "::";
    private static final long MB = 1024L * 1024;

    private final LibraryProperties properties;

    /**
     * @param wanted exact versions by name: {@code group:artifact}, or {@code group::artifact} for a library written in Scala.
     * @throws LibraryException when they cannot be had.
     */
    public List<Library> fetch(Map<String, String> wanted) throws InterruptedException {
        Map<GuestLibraries.Artifact, String> versions = wanted.entrySet().stream().collect(Collectors.toMap(library -> toArtifact(library.getKey()), Map.Entry::getValue, LibraryFetcher::requireSame));
        GuestLibraries.requireOthers(versions.keySet());
        return versions.isEmpty() ? List.of() : downloadInTime(versions);
    }

    /** Nothing is kept between builds, so no version of a worker depends on what another one downloaded. */
    private List<Library> downloadInTime(Map<GuestLibraries.Artifact, String> versions) throws InterruptedException {
        Path folder = createFolder();
        try {
            return LimitedRun.run("fetch-libraries", properties.timeout(), () -> download(versions, folder));
        } catch (SandboxKilledException e) {
            throw new LibraryException(MessageFormat.format("The libraries did not arrive within {0} seconds. Build the version again later.", String.valueOf(properties.timeout().toSeconds())));
        } finally {
            deleteFolder(folder);
        }
    }

    private List<Library> download(Map<GuestLibraries.Artifact, String> versions, Path folder) throws IOException {
        List<File> files = resolve(versions, folder);
        requireSmall(files.stream().mapToLong(File::length).sum());
        return files.stream().map(LibraryFetcher::read).toList();
    }

    private List<File> resolve(Map<GuestLibraries.Artifact, String> versions, Path folder) {
        Dependency[] dependencies = versions.entrySet().stream().map(library -> Dependency.of(toModule(library.getKey()), library.getValue())).toArray(Dependency[]::new);
        try {
            return Fetch.create().withRepositories(repository()).withCache(Cache.create().withLocation(folder.toFile())).withResolutionParams(rules(versions)).withDependencies(dependencies).fetch().stream()
                    .filter(file -> file.getName().endsWith(".jar")).toList();
        } catch (CoursierError e) {
            throw new LibraryException(MessageFormat.format("The libraries could not be downloaded: {0}", withoutPaths(e.getMessage(), folder)));
        }
    }

    private MavenRepository repository() {
        MavenRepository repository = MavenRepository.of(properties.repository().toString());
        return StringUtils.hasText(properties.username()) ? repository.withCredentials(Credentials.of(properties.username(), properties.password())) : repository;
    }

    /** Libraries get exactly the versions their author chose, also when another library asks for a newer one. */
    private static ResolutionParams rules(Map<GuestLibraries.Artifact, String> versions) {
        ResolutionParams rules = ResolutionParams.create().withForceVersions(versions.entrySet().stream().collect(Collectors.toMap(library -> toModule(library.getKey()), Map.Entry::getValue)));
        for (GuestLibraries.Artifact present : GuestLibraries.ALL) {
            rules = rules.addExclusion(present.group(), present.name());
        }
        return rules;
    }

    private void requireSmall(long bytes) {
        if (bytes > properties.maxMb() * MB) {
            throw new LibraryException(MessageFormat.format("The libraries and what they need have {0} MB together. Up to {1} MB are possible.", String.valueOf(bytes / MB + 1), String.valueOf(properties.maxMb())));
        }
    }

    private static GuestLibraries.Artifact toArtifact(String name) {
        int scala = name.indexOf(SCALA_SEPARATOR);
        return scala < 0 ? new GuestLibraries.Artifact(name.substring(0, name.indexOf(':')), name.substring(name.indexOf(':') + 1))
                : new GuestLibraries.Artifact(name.substring(0, scala), MessageFormat.format("{0}_3", name.substring(scala + SCALA_SEPARATOR.length())));
    }

    private static Module toModule(GuestLibraries.Artifact artifact) {
        return Module.of(artifact.group(), artifact.name());
    }

    private static String requireSame(String first, String second) {
        if (!first.equals(second)) {
            throw new LibraryException(MessageFormat.format("A library is there twice, with the versions {0} and {1}.", first, second));
        }
        return first;
    }

    private static Library read(File file) {
        try {
            return Library.of(file.getName(), Files.readAllBytes(file.toPath()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The places of files on this computer mean nothing to the author. */
    private static String withoutPaths(String message, Path folder) {
        return message.lines().filter(line -> !line.contains(folder.toString())).collect(Collectors.joining("\n"));
    }

    private static Path createFolder() {
        try {
            return Files.createTempDirectory("libraries");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void deleteFolder(Path folder) {
        FileSystemUtils.deleteRecursively(folder.toFile());
    }
}
