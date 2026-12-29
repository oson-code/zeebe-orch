package uz.osoncode.zeebeorch.e2e;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Stands in for a system outside, and counts what really arrives there. */
final class PaymentService implements AutoCloseable {

    final AtomicInteger charges = new AtomicInteger();
    final List<String> keys = Collections.synchronizedList(new ArrayList<>());
    private final HttpServer server;

    PaymentService() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/charge", exchange -> {
            keys.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            byte[] answer = MessageFormat.format("'{'\"receipt\":\"r{0}\"'}'", String.valueOf(charges.incrementAndGet())).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        // takes the money and never answers
        server.createContext("/charge-and-hang", exchange -> charges.incrementAndGet());
        server.start();
    }

    /** @return host and port, as a version lists it. */
    String host() {
        return MessageFormat.format("localhost:{0}", String.valueOf(server.getAddress().getPort()));
    }

    String url(String path) {
        return MessageFormat.format("http://{0}{1}", host(), path);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
