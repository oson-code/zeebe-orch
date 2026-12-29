package uz.osoncode.zeebeorch.runtime.egress;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import javax.net.ssl.SSLHandshakeException;
import org.apache.hc.client5.http.ConnectTimeoutException;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.apache.hc.core5.io.CloseMode;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;
import uz.osoncode.zeebeorch.runtime.exception.EgressFailedException;
import uz.osoncode.zeebeorch.runtime.exception.EgressRefusedException;

/**
 * Makes HTTP calls for UI-authored code. It repeats nothing, follows no redirects and keeps no cookies: each of these could do
 * something that the code did not ask for.
 */
public class EgressClient implements AutoCloseable {

    /** Set by the client itself; a different value could confuse the other side about where a request ends. */
    private static final Set<String> RESERVED_HEADERS = Set.of("host", "content-length", "transfer-encoding", "connection", "upgrade", "te", "trailer", "proxy-authorization", "proxy-connection", "expect");
    private static final Pattern METHOD = Pattern.compile("[A-Z]{1,16}");
    /** A token of RFC 9110. With a colon in it, a name could smuggle in one of the reserved headers. */
    private static final Pattern HEADER = Pattern.compile("[A-Za-z0-9!#$%&'*+.^_`|~-]+");

    private final EgressSettings settings;
    private final CloseableHttpClient http;

    public EgressClient(EgressSettings settings) {
        this.settings = settings;
        ConnectionConfig connections = ConnectionConfig.custom().setConnectTimeout(Timeout.of(settings.connectTimeout())).setValidateAfterInactivity(TimeValue.ofSeconds(1)).setTimeToLive(TimeValue.ofMinutes(1)).build();
        this.http = HttpClients.custom()
                .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create().setDnsResolver(new GuardedDns(settings.openedHosts())).setDefaultConnectionConfig(connections)
                        .setMaxConnTotal(settings.maxConnections()).setMaxConnPerRoute(settings.maxConnections()).build())
                .disableAutomaticRetries().disableRedirectHandling().disableCookieManagement().disableAuthCaching().setUserAgent("zeebe-orch-worker").build();
    }

    /**
     * Sends a request and waits for the answer.
     *
     * @param onStart gets a way to break the call off.
     * @throws EgressRefusedException when the call is not allowed. Nothing was sent.
     * @throws EgressFailedException  when there is no usable answer.
     */
    public EgressResponse send(EgressPolicy policy, EgressRequest request, Consumer<Runnable> onStart) {
        HttpUriRequestBase message = toMessage(policy, request);
        Duration limit = request.timeoutMs() == null ? settings.timeout() : Duration.ofMillis(Math.min(request.timeoutMs(), settings.maxTimeout().toMillis()));
        onStart.accept(message::cancel);
        Thread watch = Thread.ofVirtual().start(() -> cancelAfter(message, limit));
        try {
            return http.execute(message, answer -> read(answer, request));
        } catch (GuardedDns.PrivateAddressException e) {
            throw new EgressRefusedException(e.getMessage());
        } catch (IOException e) {
            String reason = message.isCancelled() ? MessageFormat.format("no answer within {0} ms", String.valueOf(limit.toMillis())) : Objects.requireNonNullElse(e.getMessage(), e.getClass().getSimpleName());
            throw new EgressFailedException(MessageFormat.format("{0} {1} failed: {2}", request.method(), message.getAuthority(), reason), !request.reads() && !neverConnected(e), e);
        } finally {
            watch.interrupt();
        }
    }

    @Override
    public void close() {
        http.close(CloseMode.IMMEDIATE);
    }

    private static HttpUriRequestBase toMessage(EgressPolicy policy, EgressRequest request) {
        URI address;
        try {
            address = new URI(Objects.requireNonNullElse(request.url(), ""));
        } catch (URISyntaxException e) {
            throw new EgressRefusedException(MessageFormat.format("this is not an address: {0}", e.getReason()));
        }
        policy.check(address);
        if (!METHOD.matcher(request.method()).matches() || "CONNECT".equals(request.method()) || "TRACE".equals(request.method())) {
            throw new EgressRefusedException("this HTTP method cannot be used");
        }
        HttpUriRequestBase message = new HttpUriRequestBase(request.method(), address);
        request.headers().forEach((name, value) -> addHeader(message, name, value));
        byte[] content = contentOf(request);
        if (content != null) {
            // the code sets the content type as a header
            message.setEntity(new ByteArrayEntity(content, null));
        }
        return message;
    }

    private static byte[] contentOf(EgressRequest request) {
        try {
            return request.content();
        } catch (IllegalArgumentException e) {
            throw new EgressRefusedException("the body is not valid Base64");
        }
    }

    private static void addHeader(HttpUriRequestBase message, String name, String value) {
        if (!HEADER.matcher(name).matches()) {
            throw new EgressRefusedException("the name of a header contains characters that are not allowed there");
        }
        if (RESERVED_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
            throw new EgressRefusedException(MessageFormat.format("the header {0} is set automatically", name));
        }
        if (value == null || value.chars().anyMatch(c -> c < ' ' && c != '\t')) {
            throw new EgressRefusedException(MessageFormat.format("the header {0} has no value or contains a line break", name));
        }
        message.addHeader(name, value);
    }

    private EgressResponse read(ClassicHttpResponse answer, EgressRequest request) throws IOException {
        Map<String, String> headers = new TreeMap<>();
        answer.headerIterator().forEachRemaining(header -> headers.merge(header.getName().toLowerCase(Locale.ROOT), header.getValue(), (first, next) -> MessageFormat.format("{0}, {1}", first, next)));
        HttpEntity entity = answer.getEntity();
        if (entity == null) {
            return new EgressResponse(answer.getCode(), headers, "");
        }
        byte[] body = entity.getContent().readNBytes(settings.maxAnswerBytes() + 1);
        if (body.length > settings.maxAnswerBytes()) {
            throw new IOException(MessageFormat.format("the answer is larger than {0} bytes", String.valueOf(settings.maxAnswerBytes())));
        }
        ContentType type = ContentType.parseLenient(entity.getContentType());
        Charset charset = type == null || type.getCharset() == null ? StandardCharsets.UTF_8 : type.getCharset();
        return new EgressResponse(answer.getCode(), headers, request.base64() ? Base64.getEncoder().encodeToString(body) : new String(body, charset));
    }

    private static boolean neverConnected(IOException e) {
        return e instanceof ConnectException || e instanceof ConnectTimeoutException || e instanceof UnknownHostException || e instanceof SSLHandshakeException;
    }

    private static void cancelAfter(HttpUriRequestBase message, Duration limit) {
        try {
            Thread.sleep(limit);
            message.cancel();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
