package uz.osoncode.zeebeorch.orchestrator.support;

import io.camunda.client.CamundaClient;
import java.net.URI;
import java.text.MessageFormat;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.util.TestSocketUtils;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import uz.osoncode.zeebeorch.orchestrator.OrchestratorApplication;
import uz.osoncode.zeebeorch.zeebe.connection.CamundaEnvironment;
import uz.osoncode.zeebeorch.zeebe.support.CamundaServer;

/** The real orchestrator with real PostgreSQL, Redis and Camunda. Shared by all tests of a run; it can be stopped and started again. */
public final class Orchestrator {

    public static final String ADMIN_PASSWORD = "test-admin-password";
    public static final CamundaClient CAMUNDA;

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8.8.4-alpine").withExposedPorts(6379);
    private static final CamundaEnvironment ENVIRONMENT;
    /** Linux takes the ports of outgoing connections from here on, so one of them could be gone when the orchestrator starts again. */
    private static final int FIRST_OUTGOING_PORT = 32_768;
    private static final int PORT = freePort();
    private static final int GRPC_PORT = freePort();
    private static ConfigurableApplicationContext context;
    private static Map<String, String> more = Map.of();

    static {
        // no lambda here: another thread would wait for this class to finish initialising
        CompletableFuture<Void> databases = Startables.deepStart(POSTGRES, REDIS);
        ENVIRONMENT = CamundaServer.environment("default", true);
        CAMUNDA = CamundaServer.client();
        databases.join();
    }

    private Orchestrator() {
    }

    public static synchronized void start() {
        if (context == null) {
            context = new SpringApplicationBuilder(OrchestratorApplication.class).run(arguments(settings()));
        }
    }

    /** Starts it with further settings, again if it runs with others. They stay until the next call. */
    public static synchronized void startWith(Map<String, String> settings) {
        if (!more.equals(settings)) {
            stop();
            more = settings;
        }
        start();
    }

    public static synchronized void stop() {
        if (context != null) {
            context.close();
            context = null;
        }
    }

    public static String redisUri() {
        return MessageFormat.format("redis://{0}:{1}", REDIS.getHost(), String.valueOf(REDIS.getMappedPort(6379)));
    }

    /** @return an API client that acts as the first administrator. */
    public static Api admin() {
        return anonymous().withBasic("admin", ADMIN_PASSWORD);
    }

    public static Api anonymous() {
        return new Api(URI.create(url()));
    }

    /** @return the address, which stays the same after a restart. */
    public static String url() {
        return MessageFormat.format("http://localhost:{0}", String.valueOf(PORT));
    }

    public static int grpcPort() {
        return GRPC_PORT;
    }

    public static <T> T bean(Class<T> type) {
        return context.getBean(type);
    }

    private static int freePort() {
        int port = TestSocketUtils.findAvailableTcpPort();
        while (port >= FIRST_OUTGOING_PORT) {
            port = TestSocketUtils.findAvailableTcpPort();
        }
        return port;
    }

    /** @return its settings, for starting another one beside it. */
    public static Map<String, String> settings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("server.port", String.valueOf(PORT));
        // Camunda's Spring Boot starter is only here for the worker methods of SpringStarterIT
        settings.put("spring.autoconfigure.exclude", "io.camunda.client.spring.configuration.CamundaAutoConfiguration");
        settings.put("spring.grpc.server.port", String.valueOf(GRPC_PORT));
        settings.put("management.server.port", "0");
        settings.put("server.servlet.session.cookie.secure", "false");
        settings.put("spring.datasource.url", POSTGRES.getJdbcUrl());
        settings.put("spring.datasource.username", POSTGRES.getUsername());
        settings.put("spring.datasource.password", POSTGRES.getPassword());
        settings.put("access.first-admin.username", "admin");
        settings.put("access.first-admin.password", ADMIN_PASSWORD);
        settings.put("services.camunda.environments.default.grpc-address", ENVIRONMENT.grpcAddress().toString());
        settings.put("services.camunda.environments.default.rest-address", ENVIRONMENT.restAddress().toString());
        settings.put("services.brokers.transports.redis.uri", redisUri());
        settings.put("secrets.active-key", "test");
        settings.put("secrets.keys.test", Base64.getEncoder().encodeToString(new byte[32]));
        settings.put("job-flow.max-outage", "4s");
        settings.put("job-flow.cancel-check", "2s");
        settings.put("management.tracing.export.otlp.enabled", "false");
        settings.putAll(more);
        return settings;
    }

    public static String[] arguments(Map<String, String> settings) {
        return settings.entrySet().stream().map(entry -> MessageFormat.format("--{0}={1}", entry.getKey(), entry.getValue())).toArray(String[]::new);
    }
}
