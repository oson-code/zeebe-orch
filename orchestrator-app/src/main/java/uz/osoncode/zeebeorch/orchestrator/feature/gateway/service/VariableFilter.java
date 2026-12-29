package uz.osoncode.zeebeorch.orchestrator.feature.gateway.service;

import java.util.Locale;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.json.JsonMapper;

/** Finds searches that filter by variables. Asking for "1*", then "12*" and so on would give a value away step by step. */
final class VariableFilter {

    private static final Set<String> FIELDS = Set.of("variables", "localvariables", "processinstancevariables");

    private VariableFilter() {
    }

    /** @return true as well for a body that is not JSON, because Camunda may read it differently. */
    static boolean isUsed(byte[] body) {
        try (JsonParser parser = JsonMapper.shared().createParser(body)) {
            for (JsonToken token = parser.nextToken(); token != null; token = parser.nextToken()) {
                if (token == JsonToken.PROPERTY_NAME && FIELDS.contains(parser.currentName().toLowerCase(Locale.ROOT))) {
                    return true;
                }
            }
            return false;
        } catch (JacksonException e) {
            return true;
        }
    }
}
