package uz.osoncode.zeebeorch.e2e.conformance;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/** The world outside: notes what the worker program reports, and tells it when it may go on. */
final class TestService implements AutoCloseable {

    private final Map<String, AtomicInteger> reports = new ConcurrentHashMap<>();
    private final Set<String> released = ConcurrentHashMap.newKeySet();
    private final HttpServer server;

    TestService() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        Stream.of("started", "cancelled", "charges").forEach(what -> server.createContext(MessageFormat.format("/{0}/", what), exchange -> answer(exchange, count(exchange.getRequestURI().getPath()))));
        server.createContext("/released/", exchange -> answer(exchange, String.valueOf(released.contains(lastPart(exchange.getRequestURI().getPath())))));
        server.start();
    }

    String url() {
        return MessageFormat.format("http://localhost:{0}", String.valueOf(server.getAddress().getPort()));
    }

    void release(String job) {
        released.add(job);
    }

    int started(String job) {
        return reported("started", job);
    }

    int cancelled(String job) {
        return reported("cancelled", job);
    }

    int charges(String job) {
        return reported("charges", job);
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private int reported(String what, String job) {
        AtomicInteger count = reports.get(MessageFormat.format("/{0}/{1}", what, job));
        return count == null ? 0 : count.get();
    }

    private String count(String path) {
        return String.valueOf(reports.computeIfAbsent(path, any -> new AtomicInteger()).incrementAndGet());
    }

    private static String lastPart(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static void answer(HttpExchange exchange, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
