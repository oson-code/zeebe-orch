package uz.osoncode.zeebeorch.zeebe.support;

import io.camunda.client.CamundaClient;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.containers.wait.strategy.WaitStrategy;
import org.testcontainers.utility.MountableFile;
import uz.osoncode.zeebeorch.zeebe.connection.CamundaClients;
import uz.osoncode.zeebeorch.zeebe.connection.CamundaEnvironment;

/** One real Camunda per test run. System property {@code camunda.grpc} (with {@code camunda.rest}) uses a running cluster instead. */
public final class CamundaServer {

    private static final int GRPC = 26500;
    private static final int REST = 8080;
    private static final int MANAGEMENT = 9600;
    /** Linux takes the ports of outgoing connections from here on. */
    private static final int FIRST_OUTGOING_PORT = 32_768;
    private static final WaitStrategy READY = Wait.forHttp("/actuator/health/status").forPort(MANAGEMENT).withStartupTimeout(Duration.ofMinutes(4));
    private static GenericContainer<?> container;

    private CamundaServer() {
    }

    /** @return how to reach Camunda over the given protocol. */
    public static synchronized CamundaEnvironment environment(String id, boolean preferRest) {
        String grpc = System.getProperty("camunda.grpc");
        String rest = System.getProperty("camunda.rest");
        if (grpc == null) {
            start();
            grpc = address(GRPC);
            rest = address(REST);
        }
        return new CamundaEnvironment(id, URI.create(grpc), URI.create(rest), preferRest, true, null, CamundaEnvironment.Credentials.NONE, Duration.ofSeconds(10));
    }

    public static CamundaClient client() {
        return CamundaClients.create(environment("test", false));
    }

    /** Ends it as a crash would. */
    public static synchronized void kill() {
        Assumptions.assumeTrue(container != null, "a cluster of your own is not killed");
        container.getDockerClient().killContainerCmd(container.getContainerId()).exec();
    }

    /** Starts it again after {@link #kill()}, with the same data and address. */
    public static synchronized void startAgain() {
        container.getDockerClient().startContainerCmd(container.getContainerId()).exec();
        READY.waitUntilReady(container);
    }

    private static void start() {
        if (container == null) {
            container = new GenericContainer<>("camunda/camunda:8.10.16").withExposedPorts(GRPC, REST, MANAGEMENT)
                    .withCopyFileToContainer(MountableFile.forClasspathResource("camunda/application.yaml", 0644), "/usr/local/camunda/config/application.yaml")
                    .waitingFor(READY);
            // chosen here, because Docker gives other ports when a container starts again
            container.setPortBindings(Stream.of(GRPC, REST, MANAGEMENT).map(port -> MessageFormat.format("{0}:{1}", String.valueOf(freePort()), String.valueOf(port))).toList());
            container.start();
        }
    }

    private static int freePort() {
        while (true) {
            try (ServerSocket socket = new ServerSocket(ThreadLocalRandom.current().nextInt(20_000, FIRST_OUTGOING_PORT))) {
                return socket.getLocalPort();
            } catch (IOException e) {
                // taken, so another one
            }
        }
    }

    private static String address(int port) {
        return MessageFormat.format("http://{0}:{1}", container.getHost(), String.valueOf(container.getMappedPort(port)));
    }
}
