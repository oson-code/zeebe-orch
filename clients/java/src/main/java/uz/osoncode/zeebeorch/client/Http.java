package uz.osoncode.zeebeorch.client;

import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapSetter;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.Map;
import java.util.function.Supplier;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.api.error.ApiError;

/** JSON over HTTP, with the token and the current trace. */
final class Http {

    private static final TextMapSetter<HttpRequest.Builder> HEADERS = (request, name, value) -> request.setHeader(name, value);
    private static final int SERVER_ERROR = 500;

    private final HttpClient client;
    private final URI base;
    private final Supplier<String> token;
    private final Duration timeout;
    private final JsonMapper json;

    /** @param token asked before every call, so that a renewed token is used at once. */
    Http(URI base, Supplier<String> token, Duration timeout, JsonMapper json) {
        this.client = HttpClient.newBuilder().connectTimeout(timeout).build();
        this.base = base;
        this.token = token;
        this.timeout = timeout;
        this.json = json;
    }

    JsonMapper json() {
        return json;
    }

    <T> T post(String path, Object body, Class<T> answer) {
        return call("POST", path, body, Map.of(), answer);
    }

    /**
     * Calls the orchestrator once.
     *
     * @return the answer, or null when it has no body.
     * @throws RefusedException     when it says no.
     * @throws UnreachableException when there is no usable answer.
     */
    <T> T call(String method, String path, Object body, Map<String, String> headers, Class<T> answer) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(MessageFormat.format("{0}{1}", base, path))).timeout(timeout)
                .header("Authorization", MessageFormat.format("Bearer {0}", token.get())).header("Content-Type", "application/json").header("Accept", "application/json, */*;q=0.5")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
        headers.forEach(request::setHeader);
        W3CTraceContextPropagator.getInstance().inject(Context.current(), request, HEADERS);
        return read(send(request.build()), answer);
    }

    private HttpResponse<byte[]> send(HttpRequest request) {
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            throw new UnreachableException("the orchestrator cannot be reached", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UnreachableException("interrupted while waiting for the orchestrator", e);
        }
    }

    private <T> T read(HttpResponse<byte[]> response, Class<T> answer) {
        if (response.statusCode() >= SERVER_ERROR) {
            throw new UnreachableException(MessageFormat.format("the orchestrator answered with status {0}", response.statusCode()), null);
        }
        if (response.statusCode() >= HttpURLConnection.HTTP_MULT_CHOICE) {
            throw refusal(response);
        }
        if (response.body().length == 0 || answer == Void.class) {
            return null;
        }
        return answer == byte[].class ? answer.cast(response.body()) : json.readValue(response.body(), answer);
    }

    private RefusedException refusal(HttpResponse<byte[]> response) {
        try {
            ApiError error = json.readValue(response.body(), ApiError.class);
            String message = error.fields() == null || error.fields().isEmpty() ? error.message() : MessageFormat.format("{0}: {1}", error.message(), error.fields());
            return new RefusedException(response.statusCode(), error.code(), message);
        } catch (JacksonException e) {
            // from a proxy in between, or passed on from Camunda
            return new RefusedException(response.statusCode(), null, new String(response.body(), StandardCharsets.UTF_8));
        }
    }

    void close() {
        client.close();
    }
}
