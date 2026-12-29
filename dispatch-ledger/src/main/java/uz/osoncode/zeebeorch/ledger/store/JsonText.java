package uz.osoncode.zeebeorch.ledger.store;

import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** JSON columns as maps. Keys are sorted, so equal content gives equal text. */
final class JsonText {

    private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private JsonText() {
    }

    static String write(Map<String, Object> value) {
        return JSON.writeValueAsString(value);
    }

    static Map<String, Object> read(String text) {
        return text == null ? Map.of() : JSON.readValue(text, MAP);
    }
}
