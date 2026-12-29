package uz.osoncode.zeebeorch.e2e.conformance;

import java.nio.file.Path;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.output.ToStringConsumer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.utility.DockerImageName;

/** A worker program in an image. */
final class ContainerProgram implements WorkerProgram {

    private static final int STOP_SECONDS = 60;

    private final Supplier<GenericContainer<?>> image;
    private final ToStringConsumer output = new ToStringConsumer();
    private GenericContainer<?> container;

    ContainerProgram(Supplier<GenericContainer<?>> image) {
        this.image = image;
    }

    /** An image that is there already. */
    static ContainerProgram ofImage(String name) {
        return new ContainerProgram(() -> new GenericContainer<>(DockerImageName.parse(name)));
    }

    /** The Python client of this project. */
    static ContainerProgram python() {
        Path folder = Path.of("").toAbsolutePath().getParent().resolve("clients/python");
        return new ContainerProgram(() -> {
            ImageFromDockerfile image = new ImageFromDockerfile("zeebe-orch-e2e-python", false);
            image.withFileFromPath("Dockerfile", folder.resolve("conformance/Dockerfile"));
            Stream.of("pyproject.toml", "README.md", "src", "conformance/worker.py").forEach(name -> image.withFileFromPath(name, folder.resolve(name)));
            return new GenericContainer<>(image);
        });
    }

    @Override
    public void start(Map<String, String> environment) {
        container = image.get().withNetworkMode("host").withEnv(environment).withLogConsumer(output);
        container.start();
    }

    @Override
    public void stop() {
        if (container.getContainerId() != null) {
            container.getDockerClient().stopContainerCmd(container.getContainerId()).withTimeout(STOP_SECONDS).exec();
            container.stop();
        }
    }

    @Override
    public void kill() {
        if (container != null && container.getContainerId() != null) {
            container.getDockerClient().killContainerCmd(container.getContainerId()).exec();
            container.stop();
        }
    }

    @Override
    public String output() {
        return output.toUtf8String();
    }
}
