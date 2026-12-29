package uz.osoncode.zeebeorch.client;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.api.lease.Lease;
import uz.osoncode.zeebeorch.transport.envelope.DeliveryMode;
import uz.osoncode.zeebeorch.transport.envelope.JobDetails;
import uz.osoncode.zeebeorch.transport.envelope.JobEnvelope;
import uz.osoncode.zeebeorch.transport.envelope.JobKind;
import uz.osoncode.zeebeorch.transport.envelope.LeaseTerms;

/** Remembers what a worker sends to the orchestrator. It is in this package because only the client can make a {@link Job}. */
public final class StubOrchestrator implements AutoCloseable {

    public static final long JOB_KEY = 2251799813685479L;
    public static final Instant DEADLINE = Instant.parse("2030-01-02T03:04:05Z");

    /**
     * What arrived.
     *
     * @param body the JSON, or a text for everything else.
     */
    public record Request(String method, String path, String authorization, JsonNode body) {
    }

    private final JsonMapper json = JsonMapper.builder().build();
    private final BlockingQueue<Request> requests = new LinkedBlockingQueue<>();
    private final HttpServer server;
    private final Http http;
    private volatile byte[] reply = new byte[0];

    public StubOrchestrator() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/", this::answer);
        server.start();
        URI address = URI.create(url());
        http = new Http(address, () -> "token", Duration.ofSeconds(5), json);
    }

    private void answer(HttpExchange exchange) throws IOException {
        try (exchange) {
            byte[] body = exchange.getRequestBody().readAllBytes();
            requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().toString(), exchange.getRequestHeaders().getFirst("Authorization"), body.length == 0 ? null : read(exchange, body)));
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, reply.length == 0 ? -1 : reply.length);
            exchange.getResponseBody().write(reply);
        }
    }

    private JsonNode read(HttpExchange exchange, byte[] body) {
        boolean isJson = exchange.getRequestHeaders().getFirst("Content-Type").contains("json");
        return isJson ? json.readTree(body) : json.getNodeFactory().stringNode(new String(body, StandardCharsets.UTF_8));
    }

    /** @return where it listens. */
    public String url() {
        return MessageFormat.format("http://127.0.0.1:{0}", String.valueOf(server.getAddress().getPort()));
    }

    /** Sets the body of the following answers. */
    public void reply(byte[] body) {
        reply = body;
    }

    public Job job(Map<String, Object> variables) {
        return job(details(JobKind.BPMN_ELEMENT, null, null), variables);
    }

    public Job job(JobDetails details, Map<String, Object> variables) {
        JobEnvelope envelope = new JobEnvelope("1.0", DeliveryMode.ACTIVE, UUID.randomUUID(), "lease", 1, 1, "key", "default", "acme", "charge", JOB_KEY, DEADLINE, new LeaseTerms(DEADLINE, 60, 10),
                details, null, null, Map.of("region", "eu"), variables);
        return new Job(envelope, new Lease("worker", "claim", "lease", 1), new LeaseCalls(http), new CamundaApi(http, "/camunda/v2", null), json);
    }

    public static JobDetails details(JobKind kind, String listenerEvent, Map<String, Object> userTask) {
        return new JobDetails(kind, listenerEvent, 11, 12L, "order", 13, 4, "pay", 14, 3, 50, List.of("vip"), "order-7", "default", userTask, List.of());
    }

    /** @return what the answer looks like on the wire. */
    public Request sent(Answer answer) {
        answer.send(new LeaseCalls(http), UUID.randomUUID(), new Lease("worker", "claim", "lease", 1));
        return next();
    }

    /** @return the oldest request not looked at yet. */
    public Request next() {
        return requests.remove();
    }

    /** @return whether nothing arrived that a test has not looked at. */
    public boolean isIdle() {
        return requests.isEmpty();
    }

    @Override
    public void close() {
        http.close();
        server.stop(0);
    }
}
