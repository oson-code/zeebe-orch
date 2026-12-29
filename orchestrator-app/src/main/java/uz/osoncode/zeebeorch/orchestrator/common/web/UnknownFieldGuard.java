package uz.osoncode.zeebeorch.orchestrator.common.web;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.stereotype.Component;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.deser.DeserializationProblemHandler;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Refuses fields that a request of a person or script doesn't have.
 *
 * <p>Otherwise a mistyped limit in a permission would be ignored, and the permission would hold for everything. The
 * types of the worker API are not in these packages: there, unknown fields come from newer clients and are ignored.
 */
@Component
public class UnknownFieldGuard implements JsonMapperBuilderCustomizer {

    private static final String REQUESTS = "uz.osoncode.zeebeorch.orchestrator.feature.";

    @Override
    public void customize(JsonMapper.Builder builder) {
        builder.addHandler(new DeserializationProblemHandler() {
            @Override
            public boolean handleUnknownProperty(DeserializationContext context, JsonParser parser, ValueDeserializer<?> deserializer, Object target, String field) {
                if (deserializer.handledType().getName().startsWith(REQUESTS)) {
                    throw UnrecognizedPropertyException.from(parser, deserializer.handledType(), field, deserializer.getKnownPropertyNames());
                }
                return false;
            }
        });
    }
}
