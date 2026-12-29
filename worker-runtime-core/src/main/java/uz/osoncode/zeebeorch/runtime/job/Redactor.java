package uz.osoncode.zeebeorch.runtime.job;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** Hides secret values in texts that leave the runtime, such as logs and error messages. */
public final class Redactor {

    private final Map<String, String> replacements = new LinkedHashMap<>();

    /** @param secrets the values by name. */
    public Redactor(Map<String, String> secrets) {
        // longer values first, because one secret may contain another
        secrets.entrySet().stream().filter(secret -> !secret.getValue().isEmpty()).sorted(Comparator.comparingInt((Map.Entry<String, String> secret) -> secret.getValue().length()).reversed())
                .forEach(secret -> formsOf(secret.getValue()).forEach(form -> replacements.putIfAbsent(form, MessageFormat.format("***{0}***", secret.getKey()))));
    }

    public String clean(String text) {
        if (text == null) {
            return null;
        }
        String clean = text;
        for (Map.Entry<String, String> replacement : replacements.entrySet()) {
            clean = clean.replace(replacement.getKey(), replacement.getValue());
        }
        return clean;
    }

    /** The value as it is, and the ways it often appears in addresses, headers and JSON. */
    private static List<String> formsOf(String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        String quoted = JsonMapper.shared().writeValueAsString(value);
        return List.of(value, quoted.substring(1, quoted.length() - 1), URLEncoder.encode(value, StandardCharsets.UTF_8), URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20"),
                Base64.getEncoder().encodeToString(bytes), Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
    }
}
