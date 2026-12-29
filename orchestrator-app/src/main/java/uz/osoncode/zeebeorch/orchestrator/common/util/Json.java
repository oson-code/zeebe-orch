package uz.osoncode.zeebeorch.orchestrator.common.util;

import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** JSON columns. */
@Component
@RequiredArgsConstructor
public class Json {

    private static final TypeReference<Map<String, String>> TEXT_MAP = new TypeReference<>() {
    };
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };
    private static final TypeReference<List<String>> TEXT_LIST = new TypeReference<>() {
    };

    private final JsonMapper mapper;

    public String write(Object value) {
        return mapper.writeValueAsString(value);
    }

    public Map<String, String> textMap(String text) {
        return text == null ? Map.of() : mapper.readValue(text, TEXT_MAP);
    }

    public Map<String, Object> map(String text) {
        return text == null ? null : mapper.readValue(text, MAP);
    }

    public List<String> textList(String text) {
        return text == null ? List.of() : mapper.readValue(text, TEXT_LIST);
    }

    public Map<String, Object> toMap(Object value) {
        return mapper.convertValue(value, MAP);
    }

    public Object value(String text) {
        return text == null ? null : mapper.readValue(text, Object.class);
    }
}
