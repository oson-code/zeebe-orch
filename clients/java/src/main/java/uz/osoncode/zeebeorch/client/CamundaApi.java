package uz.osoncode.zeebeorch.client;

import java.text.MessageFormat;
import java.util.HashMap;
import java.util.Map;

/**
 * Camunda's REST API, reached through the orchestrator, which adds the credentials. Paths and bodies are those of
 * Camunda's own documentation, without {@code /v2}: {@code /process-instances}, {@code /messages/publication} and so on.
 *
 * <p>Refused calls throw {@link RefusedException}, whose message is Camunda's answer.
 */
public final class CamundaApi {

    private final Http http;
    private final String prefix;
    private final Map<String, String> headers;

    CamundaApi(Http http, String prefix, String tenantId) {
        this.http = http;
        this.prefix = prefix;
        this.headers = tenantId == null ? Map.of() : Map.of("X-Tenant-Id", tenantId);
    }

    /**
     * Reads something.
     *
     * @param path   the path, with its query.
     * @param answer the type of the answer; {@code Map.class} for any.
     * @param <T>    the type of the answer.
     * @return the answer.
     */
    public <T> T get(String path, Class<T> answer) {
        return http.call("GET", path(path), null, headers, answer);
    }

    /**
     * Searches. Search addresses take their filter as a body.
     *
     * @param path   the path, such as {@code /process-instances/search}.
     * @param filter the search.
     * @param answer the type of the answer; {@code Map.class} for any.
     * @param <T>    the type of the answer.
     * @return the answer.
     */
    public <T> T search(String path, Object filter, Class<T> answer) {
        return http.call("POST", path(path), filter, headers, answer);
    }

    /**
     * Changes something, at most once per key: when the answer got lost, the same call with the same key returns the first
     * answer instead of doing it again.
     *
     * @param idempotencyKey names this command, for example {@code job.idempotencyKey() + ":refund"}.
     * @param method         {@code POST}, {@code PUT}, {@code PATCH} or {@code DELETE}.
     * @param path           the path.
     * @param body           the body, or null.
     * @param answer         the type of the answer; {@code Void.class} for none.
     * @param <T>            the type of the answer.
     * @return the answer.
     */
    public <T> T command(String idempotencyKey, String method, String path, Object body, Class<T> answer) {
        Map<String, String> all = new HashMap<>(headers);
        all.put("Idempotency-Key", idempotencyKey);
        return http.call(method, path(path), body, all, answer);
    }

    private String path(String path) {
        return MessageFormat.format("{0}{1}", prefix, path);
    }
}
