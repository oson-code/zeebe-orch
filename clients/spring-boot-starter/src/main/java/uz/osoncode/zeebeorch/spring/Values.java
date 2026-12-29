package uz.osoncode.zeebeorch.spring;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.json.JsonMapper;

/** Converts between process variables and Java types, with the JSON settings of the application. */
final class Values {

    private final JsonMapper json;

    Values(JsonMapper json) {
        this.json = json;
    }

    /**
     * @param what names the value in the error message.
     * @throws IllegalArgumentException when the value does not fit. The message leaves the value out, because it ends up in logs.
     */
    Object read(String what, Object value, Type type) {
        if (type instanceof Class<?> plain && plain.isInstance(value)) {
            return value;
        }
        try {
            return json.convertValue(value, json.constructType(type));
        } catch (JacksonException e) {
            throw new IllegalArgumentException(MessageFormat.format("{0} cannot be read as {1}{2}", what, type.getTypeName(), place(e)));
        }
    }

    private static String place(JacksonException error) {
        String path = error.getPathReference();
        return path == null || path.isBlank() ? "" : MessageFormat.format(", see {0}", path);
    }

    /** @return the properties of an object. */
    @SuppressWarnings("unchecked")
    Map<String, Object> properties(Object value) {
        return json.convertValue(value, Map.class);
    }

    /** @return the properties of a JSON object. */
    @SuppressWarnings("unchecked")
    Map<String, Object> parse(String text) {
        return json.readValue(text, Map.class);
    }

    static String text(InputStream stream) {
        try (stream) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** @return the same with a further way to write objects. */
    Values with(JacksonModule module) {
        return new Values(json.rebuild().addModule(module).build());
    }

    String write(Object value) {
        return json.writeValueAsString(value);
    }
}
