package uz.osoncode.zeebeorch.e2e;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.springframework.test.util.TestSocketUtils;
import org.springframework.web.client.RestClient;
import uz.osoncode.zeebeorch.orchestrator.support.Api;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;

/** Another orchestrator with the same database, brokers and Camunda. It runs from the shipped JAR, so it can be killed like a server that loses power. */
final class SecondOrchestrator implements AutoCloseable {

    private static final Path JARS = Path.of("..", "orchestrator-app", "target");

    private final int port = TestSocketUtils.findAvailableTcpPort();
    private final int managementPort = TestSocketUtils.findAvailableTcpPort();
    private final Process process;

    SecondOrchestrator() {
        Map<String, String> settings = new HashMap<>(Orchestrator.settings());
        settings.putAll(Map.of("server.port", String.valueOf(port), "management.server.port", String.valueOf(managementPort), "spring.grpc.server.port", String.valueOf(TestSocketUtils.findAvailableTcpPort())));
        List<String> command = Stream.concat(Stream.of("java", "-jar", jar().toString()), Stream.of(Orchestrator.arguments(settings))).toList();
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(new File("target/second-orchestrator.log")).start();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    Api api() {
        return new Api(URI.create(MessageFormat.format("http://localhost:{0}", String.valueOf(port))));
    }

    boolean ready() {
        if (!process.isAlive()) {
            throw new IllegalStateException("the second orchestrator ended, see target/second-orchestrator.log");
        }
        try {
            return RestClient.create().get().uri(management("health/readiness")).retrieve().toBodilessEntity().getStatusCode().is2xxSuccessful();
        } catch (org.springframework.web.client.RestClientException e) {
            return false;
        }
    }

    /** @return whether it took jobs from Zeebe. The other one delivers the answers, because the workers talk to it. */
    boolean tookJobsOf(String jobType) {
        return RestClient.create().get().uri(management("prometheus")).retrieve().body(String.class).lines()
                .anyMatch(line -> line.startsWith("zeebe_orch_offers_total") && line.contains(jobType));
    }

    /** Gives it no time to finish anything. */
    void kill() {
        process.destroyForcibly().onExit().join();
    }

    @Override
    public void close() {
        kill();
    }

    private String management(String path) {
        return MessageFormat.format("http://localhost:{0}/actuator/{1}", String.valueOf(managementPort), path);
    }

    private static Path jar() {
        try (Stream<Path> files = Files.list(JARS)) {
            return files.filter(file -> file.toString().endsWith("-exec.jar")).findFirst().orElseThrow(() -> new IllegalStateException("build orchestrator-app first"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
