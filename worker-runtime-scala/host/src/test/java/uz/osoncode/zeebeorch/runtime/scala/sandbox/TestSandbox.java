package uz.osoncode.zeebeorch.runtime.scala.sandbox;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.runtime.scala.config.SandboxProperties;
import uz.osoncode.zeebeorch.sandbox.SandboxServer;
import uz.osoncode.zeebeorch.sandbox.SandboxSettings;
import uz.osoncode.zeebeorch.sandbox.user.SharedUser;

/** The real sandbox, but in this program and without separate Linux users. */
public final class TestSandbox implements AutoCloseable {

    private static final Path ROOT = Path.of("").toAbsolutePath().getParent();

    private final Path folder;
    private final SandboxServer server;
    public final GuestPrograms programs;
    public final SandboxProperties properties;

    public TestSandbox() {
        try {
            folder = Files.createTempDirectory("sandbox");
            String guest = classPath("guest");
            server = new SandboxServer(new SandboxSettings(folder.resolve("s.sock"), folder, guest, String.join(File.pathSeparator, guest, classPath("compiler")), 0, 0), new SharedUser());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Thread.ofPlatform().daemon().start(this::serve);
        properties = new SandboxProperties(folder.resolve("s.sock"), Duration.ofSeconds(20), Duration.ofSeconds(60), 512);
        programs = new GuestPrograms(properties, JsonMapper.shared());
    }

    /** @return the files that guest programs left behind. */
    public List<Path> leftOvers() throws IOException {
        try (Stream<Path> programs = Files.list(folder); Stream<Path> libraries = Files.list(folder.resolve("libraries"))) {
            return Stream.concat(programs.filter(path -> Files.isDirectory(path) && !path.endsWith("libraries")), libraries).toList();
        }
    }

    @Override
    public void close() throws IOException {
        server.close();
    }

    private void serve() {
        try {
            server.serve();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String classPath(String module) {
        Path target = ROOT.resolve(module).resolve("target");
        return String.join(File.pathSeparator, target.resolve("classes").toString(), MessageFormat.format("{0}/*", target.resolve("libraries")));
    }
}
