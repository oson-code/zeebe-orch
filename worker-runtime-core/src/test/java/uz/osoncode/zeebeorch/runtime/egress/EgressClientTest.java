package uz.osoncode.zeebeorch.runtime.egress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import uz.osoncode.zeebeorch.runtime.exception.EgressFailedException;
import uz.osoncode.zeebeorch.runtime.exception.EgressRefusedException;

class EgressClientTest {

    private final HttpServer server = server();
    private final EgressPolicy policy = new EgressPolicy(List.of(MessageFormat.format("localhost:{0}", String.valueOf(server.getAddress().getPort()))));
    private final EgressClient client = client(Set.of("localhost"));

    @AfterEach
    void stop() {
        client.close();
        server.stop(0);
    }

    @Test
    void shouldReturnTheAnswer_whenTheHostIsAllowed() {
        answer("/echo", 201, "salom ✓");

        EgressResponse response = send(new EgressRequest("post", url("/echo"), Map.of("X-Test", "1"), "body", null, null, null));

        assertThat(response.status()).isEqualTo(201);
        assertThat(response.body()).isEqualTo("salom ✓");
        assertThat(response.headers()).containsEntry("x-reply", "yes");
    }

    @Test
    void shouldGiveTheBytesBack_whenAskedForBase64() {
        answer("/file", 200, "abc");

        assertThat(send(new EgressRequest("GET", url("/file"), null, null, null, null, true)).body()).isEqualTo("YWJj");
    }

    @Test
    void shouldSendNothing_whenTheHostIsInsideAPrivateNetwork() {
        AtomicInteger calls = answer("/", 200, "");
        try (EgressClient strict = client(Set.of())) {
            assertThatThrownBy(() -> strict.send(policy, get("/"), stop -> { })).isInstanceOf(EgressRefusedException.class).hasMessageContaining("private network");
        }
        assertThat(calls).hasValue(0);
    }

    @Test
    void shouldReturnTheRedirect_insteadOfFollowingIt() {
        AtomicInteger secret = answer("/secret", 200, "");
        server.createContext("/go", exchange -> {
            exchange.getResponseHeaders().add("Location", url("/secret"));
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });

        assertThat(send(get("/go")).status()).isEqualTo(302);
        assertThat(secret).hasValue(0);
    }

    @Test
    void shouldFail_whenTheAnswerIsTooLarge() {
        answer("/large", 200, "x".repeat(2_000));

        assertThatThrownBy(() -> send(get("/large"))).isInstanceOf(EgressFailedException.class).hasMessageContaining("larger than 1024");
    }

    @Test
    void shouldSayWhetherSomethingMayHaveHappened_whenNoAnswerComes() {
        server.createContext("/slow", exchange -> pause());

        assertThatThrownBy(() -> send(new EgressRequest("POST", url("/slow"), null, "pay", null, 200, null))).isInstanceOfSatisfying(EgressFailedException.class, e -> assertThat(e.maybeSent()).isTrue());
        assertThatThrownBy(() -> send(new EgressRequest("GET", url("/slow"), null, null, null, 200, null))).isInstanceOfSatisfying(EgressFailedException.class, e -> assertThat(e.maybeSent()).isFalse());
        server.stop(0);
        assertThatThrownBy(() -> send(new EgressRequest("POST", url("/slow"), null, "pay", null, null, null))).isInstanceOfSatisfying(EgressFailedException.class, e -> assertThat(e.maybeSent()).isFalse());
    }

    @Test
    void shouldEndTheCall_whenItIsBrokenOff() {
        server.createContext("/slow", exchange -> pause());

        assertThatThrownBy(() -> client.send(policy, get("/slow"), stop -> Thread.ofVirtual().start(() -> {
            pause(Duration.ofMillis(200));
            stop.run();
        }))).isInstanceOf(EgressFailedException.class);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"Host|evil.org", "Transfer-Encoding|chunked", "X-A|'a\r\nX-B: b'", "'X-A\n'|a", "'Transfer-Encoding: chunked, x'|a", "'Host '|a"})
    void shouldRefuse_whenAHeaderCouldChangeTheRequest(String name, String value) {
        Map<String, String> headers = Map.of(name.translateEscapes(), value.translateEscapes());

        assertThatThrownBy(() -> send(new EgressRequest("GET", url("/"), headers, null, null, null, null))).isInstanceOf(EgressRefusedException.class);
    }

    private EgressResponse send(EgressRequest request) {
        return client.send(policy, request, stop -> { });
    }

    private EgressRequest get(String path) {
        return new EgressRequest("GET", url(path), null, null, null, null, null);
    }

    private String url(String path) {
        return MessageFormat.format("http://localhost:{0}{1}", String.valueOf(server.getAddress().getPort()), path);
    }

    private AtomicInteger answer(String path, int status, String body) {
        AtomicInteger calls = new AtomicInteger();
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        server.createContext(path, exchange -> {
            calls.incrementAndGet();
            exchange.getResponseHeaders().add("X-Reply", "yes");
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        return calls;
    }

    private static void pause() {
        pause(Duration.ofSeconds(5));
    }

    private static void pause(Duration time) {
        try {
            Thread.sleep(time);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static EgressClient client(Set<String> opened) {
        return new EgressClient(new EgressSettings(opened, Duration.ofSeconds(2), Duration.ofSeconds(3), Duration.ofSeconds(3), 1_024, 10));
    }

    private static HttpServer server() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
