package uz.osoncode.zeebeorch.runtime.egress;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A call to the outside.
 *
 * @param bodyBase64 the body when it is not text; replaces {@code body}.
 * @param timeoutMs the limit for the whole call, or null for the default.
 * @param base64    whether to give the body of the answer back as Base64, for files.
 */
public record EgressRequest(String method, String url, Map<String, String> headers, String body, String bodyBase64, Integer timeoutMs, Boolean base64) {

    public EgressRequest {
        method = method == null ? "GET" : method.toUpperCase(Locale.ROOT);
        headers = headers == null ? Map.of() : headers;
        base64 = Boolean.TRUE.equals(base64);
    }

    /** @return what to send, or null. */
    byte[] content() {
        if (bodyBase64 != null) {
            return Base64.getDecoder().decode(bodyBase64);
        }
        return body == null ? null : body.getBytes(StandardCharsets.UTF_8);
    }

    /** @return whether the call only reads, so that repeating it does no harm. */
    boolean reads() {
        return Set.of("GET", "HEAD", "OPTIONS").contains(method);
    }
}
