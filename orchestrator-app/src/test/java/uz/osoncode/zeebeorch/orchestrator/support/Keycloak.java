package uz.osoncode.zeebeorch.orchestrator.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A real identity provider with the realm that the Compose files use: ann is an administrator, bob is not. */
public final class Keycloak implements AutoCloseable {

    private static final String PASSWORD = "test-user-password";
    private static final String CLIENT_SECRET = "test-client-secret";
    private static final Path REALM = Path.of("..", "deploy", "config", "keycloak", "zeebe-orch-realm.json");
    private static final Pattern FORM = Pattern.compile("action=\"([^\"]+)\"");
    private static final int PORT = 8080;

    private final GenericContainer<?> container = new GenericContainer<>("quay.io/keycloak/keycloak:26.8.4").withExposedPorts(PORT).withCommand("start-dev", "--import-realm")
            .withEnv(Map.of("ORCH_CLIENT_SECRET", CLIENT_SECRET, "ORCH_USER_PASSWORD", PASSWORD, "ORCH_UI", Orchestrator.url()))
            .withCopyFileToContainer(MountableFile.forHostPath(REALM), "/opt/keycloak/data/import/realm.json")
            .waitingFor(Wait.forHttp("/realms/zeebe-orch").forPort(PORT).withStartupTimeout(Duration.ofMinutes(2)));

    public Keycloak() {
        container.start();
    }

    /** @return the settings with which the orchestrator offers single sign-on. */
    public Map<String, String> settings() {
        return Map.of("access.oidc.enabled", "true", "access.oidc.issuer-uri", issuer(), "access.oidc.client-id", "zeebe-orch", "access.oidc.client-secret", CLIENT_SECRET,
                "access.oidc.admin-role", "zeebe-orch-admin");
    }

    /**
     * Signs in as a browser does: from the orchestrator to the provider's form and back.
     *
     * @return the session cookie of the orchestrator.
     */
    public String signIn(String username) {
        CookieManager cookies = new BrowserCookies();
        try (HttpClient browser = HttpClient.newBuilder().cookieHandler(cookies).followRedirects(HttpClient.Redirect.ALWAYS).build()) {
            String page = send(browser, HttpRequest.newBuilder(URI.create(MessageFormat.format("{0}/oauth2/authorization/oidc", Orchestrator.url()))).build()).body();
            Matcher form = FORM.matcher(page);
            if (!form.find()) {
                throw new IllegalStateException(MessageFormat.format("no sign-in form in: {0}", page));
            }
            HttpResponse<String> end = send(browser, form(URI.create(form.group(1).replace("&amp;", "&")), Map.of("username", username, "password", PASSWORD)));
            return cookies.getCookieStore().getCookies().stream().filter(cookie -> cookie.getName().equals("ZEEBE_ORCH_SESSION")).findFirst()
                    .map(cookie -> MessageFormat.format("{0}={1}", cookie.getName(), cookie.getValue()))
                    .orElseThrow(() -> new IllegalStateException(MessageFormat.format("no session, the browser ended at {0}", end.uri())));
        }
    }

    /** @return an access token, as a script gets one. */
    public String accessToken(String username) {
        URI address = URI.create(MessageFormat.format("{0}/protocol/openid-connect/token", issuer()));
        try (HttpClient script = HttpClient.newHttpClient()) {
            JsonNode answer = JsonMapper.shared().readTree(send(script, form(address, Map.of("grant_type", "password", "client_id", "zeebe-orch", "client_secret", CLIENT_SECRET,
                    "username", username, "password", PASSWORD))).body());
            return answer.get("access_token").asString();
        }
    }

    @Override
    public void close() {
        container.stop();
    }

    private String issuer() {
        return MessageFormat.format("http://{0}:{1}/realms/zeebe-orch", container.getHost(), String.valueOf(container.getMappedPort(PORT)));
    }

    private static HttpRequest form(URI address, Map<String, String> fields) {
        String body = fields.entrySet().stream().map(field -> MessageFormat.format("{0}={1}", field.getKey(), URLEncoder.encode(field.getValue(), StandardCharsets.UTF_8))).collect(Collectors.joining("&"));
        return HttpRequest.newBuilder(address).header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private static HttpResponse<String> send(HttpClient client, HttpRequest request) {
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** On localhost Keycloak's cookies are marked secure. Browsers send them there without TLS too, Java's client does not. */
    private static final class BrowserCookies extends CookieManager {

        BrowserCookies() {
            super(null, CookiePolicy.ACCEPT_ALL);
        }

        @Override
        public void put(URI uri, Map<String, List<String>> headers) throws IOException {
            super.put(uri, headers);
            getCookieStore().getCookies().forEach(cookie -> cookie.setSecure(false));
        }
    }
}
