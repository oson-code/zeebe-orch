package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.service;

import java.text.MessageFormat;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;

/**
 * A Camunda call that a version may make, such as {@code GET /process-instances/*}.
 *
 * @param method the HTTP method.
 * @param path   the path; a {@code *} stands for one part of it.
 */
public record CamundaPermission(String method, String path) {

    private static final Pattern FORM = Pattern.compile("(GET|POST|PUT|PATCH|DELETE) (/[A-Za-z0-9*/._-]+)");

    /** @throws OrchestratorException when the text is not a permission. */
    public static CamundaPermission parse(String text) {
        Matcher parts = FORM.matcher(text);
        if (!parts.matches()) {
            throw OrchestratorException.invalid(MessageFormat.format("{0} is not a permission; write it like GET /process-instances/*", text));
        }
        return new CamundaPermission(parts.group(1), parts.group(2));
    }

    public boolean allows(String wantedMethod, String wantedPath) {
        String regex = Arrays.stream(path.split("\\*", -1)).map(Pattern::quote).collect(Collectors.joining("[^/]+"));
        return method.equals(wantedMethod) && wantedPath.matches(regex);
    }
}
