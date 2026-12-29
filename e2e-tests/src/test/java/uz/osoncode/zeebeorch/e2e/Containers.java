package uz.osoncode.zeebeorch.e2e;

import com.github.dockerjava.api.model.Bind;
import com.github.dockerjava.api.model.Capability;
import com.github.dockerjava.api.model.Volume;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.utility.MountableFile;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;

/** Builds and starts the programs of this project the way they are shipped. They share the host's network with the test. */
final class Containers {

    private static final String SOCKET_FOLDER = "/run/zeebe-orch";
    private static final Path ROOT = Path.of("").toAbsolutePath().getParent();
    static final Path ORDER_EXAMPLE = ROOT.resolve("examples/order");

    private Containers() {
    }

    /** Bundles JavaScript workers with their libraries. */
    static GenericContainer<?> jsBuilder(String token) {
        Path folder = ROOT.resolve("worker-runtime-js/builder");
        ImageFromDockerfile image = new ImageFromDockerfile("zeebe-orch-e2e-js-builder", false);
        Stream.of("Dockerfile", "package.json", "package-lock.json", "src", "shims").forEach(name -> image.withFileFromPath(name, folder.resolve(name)));
        return new GenericContainer<>(image).withNetworkMode("host").withEnv("ORCHESTRATOR_URL", Orchestrator.url()).withEnv("ORCHESTRATOR_TOKEN", token)
                .waitingFor(Wait.forLogMessage(".*waiting for builds.*", 1));
    }

    static GenericContainer<?> jsRuntime(String token, int managementPort) {
        return javaApp("worker-runtime-js", "worker-runtime-js", managementPort).withEnv("ORCHESTRATOR_URL", Orchestrator.url()).withEnv("ORCHESTRATOR_TOKEN", token).withEnv("REDIS_URI", Orchestrator.redisUri());
    }

    /** Runs the user's code, as strictly as in production. */
    static GenericContainer<?> scalaSandbox(String volume) {
        Path folder = ROOT.resolve("worker-runtime-scala");
        ImageFromDockerfile image = new ImageFromDockerfile("zeebe-orch-e2e-scala-sandbox", false).withFileFromPath("Dockerfile", ROOT.resolve("deploy/docker/scala-sandbox/Dockerfile"));
        Stream.of("guest", "compiler", "sandbox").forEach(module -> {
            image.withFileFromPath(MessageFormat.format("{0}/target/libraries", module), folder.resolve(module).resolve("target/libraries"));
            Path jar = jarOf(folder.resolve(module), MessageFormat.format("worker-runtime-scala-{0}", module));
            image.withFileFromPath(MessageFormat.format("{0}/target/{1}", module, jar.getFileName()), jar);
        });
        return new GenericContainer<>(image).withNetworkMode("none").withCreateContainerCmdModifier(command -> command.getHostConfig().withInit(true).withReadonlyRootfs(true).withCapDrop(Capability.ALL)
                        .withCapAdd(Capability.SETUID, Capability.SETGID, Capability.CHOWN, Capability.KILL).withSecurityOpts(List.of("no-new-privileges")).withPidsLimit(2_000L).withMemory(2L << 30)
                        .withTmpFs(Map.of("/work", "mode=0711,size=256m", "/tmp", "mode=0700,size=16m")).withBinds(new Bind(volume, new Volume(SOCKET_FOLDER))))
                .waitingFor(Wait.forLogMessage(".*the sandbox is ready.*", 1));
    }

    static GenericContainer<?> scalaRuntime(String token, String volume, int managementPort) {
        return javaApp("worker-runtime-scala/host", "worker-runtime-scala", managementPort).withEnv("ORCHESTRATOR_URL", Orchestrator.url()).withEnv("ORCHESTRATOR_TOKEN", token).withEnv("REDIS_URI", Orchestrator.redisUri())
                .withCreateContainerCmdModifier(command -> command.getHostConfig().withBinds(new Bind(volume, new Volume(SOCKET_FOLDER))));
    }

    /** The Python workers of the order example. */
    static GenericContainer<?> orderWorkers() {
        Path client = ROOT.resolve("clients/python");
        // the second build context of the example's own Dockerfile is not possible here, so its files join the first
        ImageFromDockerfile image = new ImageFromDockerfile("zeebe-orch-e2e-order-workers", false).withFileFromPath("worker.py", ORDER_EXAMPLE.resolve("worker.py"))
                .withFileFromString("Dockerfile", read(ORDER_EXAMPLE.resolve("Dockerfile")).replace("COPY --from=example", "COPY"));
        Stream.of("pyproject.toml", "README.md", "src").forEach(name -> image.withFileFromPath(name, client.resolve(name)));
        return new GenericContainer<>(image).withNetworkMode("host");
    }

    /** The bank, the archive and the shop of the order example, which count what arrives. */
    static GenericContainer<?> orderShop(int port) {
        return new GenericContainer<>("python:3.14-slim").withNetworkMode("host").withEnv("SHOP_PORT", String.valueOf(port)).withCopyFileToContainer(MountableFile.forHostPath(ORDER_EXAMPLE.resolve("shop.py")), "/shop.py")
                .withCommand("python", "-u", "/shop.py").waitingFor(Wait.forLogMessage(".*the shop listens.*", 1));
    }

    static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static GenericContainer<?> javaApp(String folder, String module, int managementPort) {
        ImageFromDockerfile image = new ImageFromDockerfile(MessageFormat.format("zeebe-orch-e2e-{0}", module), false)
                .withFileFromPath("Dockerfile", ROOT.resolve("deploy/docker/java-app/Dockerfile")).withFileFromPath("app.jar", jarOf(ROOT.resolve(folder), module)).withBuildArg("JAR", "app.jar");
        return new GenericContainer<>(image).withNetworkMode("host").withEnv("SERVER_PORT", "0").withEnv("MANAGEMENT_PORT", String.valueOf(managementPort))
                .withEnv("MANAGEMENT_TRACING_EXPORT_OTLP_ENABLED", "false").waitingFor(Wait.forLogMessage(".*Started .*Application.*", 1)).withStartupTimeout(Duration.ofSeconds(90));
    }

    private static Path jarOf(Path folder, String module) {
        try (Stream<Path> files = Files.list(folder.resolve("target"))) {
            return files.filter(file -> file.getFileName().toString().matches(MessageFormat.format("{0}-[0-9].*(?<!sources|javadoc|tests)[.]jar", module))).findFirst()
                    .orElseThrow(() -> new IllegalStateException(MessageFormat.format("build {0} first", module)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
