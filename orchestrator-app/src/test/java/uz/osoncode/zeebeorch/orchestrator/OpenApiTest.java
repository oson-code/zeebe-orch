package uz.osoncode.zeebeorch.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.yaml.snakeyaml.Yaml;
import uz.osoncode.zeebeorch.api.error.ApiError;
import uz.osoncode.zeebeorch.transport.envelope.JobEnvelope;

/** Compares the published API description with the code, so that it can never fall behind. */
class OpenApiTest {

    private static final Map<String, Object> API = load();
    private static final Map<String, Object> SCHEMAS = at(API, "components", "schemas");
    private static final Set<String> VERBS = Set.of("get", "post", "put", "patch", "delete");

    /** An address with everything the code says about it. */
    private record Endpoint(String verb, String path, Method method) {

        String name() {
            return MessageFormat.format("{0} {1}", verb.toUpperCase(Locale.ROOT), path);
        }
    }

    static Stream<Arguments> endpoints() {
        return endpointList().stream().map(endpoint -> Arguments.of(endpoint.name(), endpoint));
    }

    static Stream<Arguments> types() {
        Map<String, Class<?>> found = new TreeMap<>();
        endpointList().forEach(endpoint -> bodyOf(endpoint).ifPresent(body -> collect(body, found)));
        endpointList().forEach(endpoint -> collect(endpoint.method().getGenericReturnType(), found));
        collect(JobEnvelope.class, found);
        collect(ApiError.class, found);
        return found.entrySet().stream().map(entry -> Arguments.of(entry.getKey(), entry.getValue()));
    }

    @Test
    void shouldDescribeExactlyTheExistingAddresses() {
        Set<String> described = new TreeSet<>();
        Map<String, Object> paths = at(API, "paths");
        paths.forEach((path, verbs) -> asMap(verbs).keySet().stream().filter(VERBS::contains).forEach(verb -> described.add(MessageFormat.format("{0} {1}", verb.toUpperCase(Locale.ROOT), path))));

        assertThat(described).containsExactlyInAnyOrderElementsOf(endpointList().stream().map(Endpoint::name).toList());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("endpoints")
    void shouldDescribeBodyAndAnswer_forEveryAddress(String name, Endpoint endpoint) {
        Map<String, Object> operation = at(API, "paths", endpoint.path(), endpoint.verb());
        ResponseStatus status = endpoint.method().getAnnotation(ResponseStatus.class);
        String expected = String.valueOf(status == null ? 200 : status.value().value());
        Map<String, Object> responses = at(operation, "responses");

        assertThat(responses).containsKey(expected);
        assertThat(refersTo(responses.get(expected))).as("answer").isEqualTo(typeName(endpoint.method().getGenericReturnType()));
        bodyOf(endpoint).ifPresent(body -> assertThat(refersTo(operation.get("requestBody"))).as("body").isEqualTo(typeName(body)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("types")
    void shouldDescribeEveryField_forEveryType(String name, Class<?> type) {
        assertThat(SCHEMAS).containsKey(name);
        Map<String, Object> schema = asMap(SCHEMAS.get(name));
        if (type.isEnum()) {
            assertThat(schema.get("enum")).asInstanceOf(InstanceOfAssertFactories.LIST).containsExactlyElementsOf(Arrays.stream(type.getEnumConstants()).map(Object::toString).toList());
            return;
        }
        List<String> fields = Arrays.stream(type.getRecordComponents()).map(RecordComponent::getName).toList();
        assertThat(asMap(schema.get("properties")).keySet()).containsExactlyElementsOf(fields);
        Arrays.stream(type.getRecordComponents()).filter(field -> field.getType().isPrimitive())
                .forEach(field -> assertThat(schema.get("required")).asInstanceOf(InstanceOfAssertFactories.LIST).contains(field.getName()));
    }

    @Test
    void shouldHaveNoUnusedTypes() {
        assertThat(types().map(arguments -> (String) arguments.get()[0])).containsAll(SCHEMAS.keySet().stream().filter(name -> !"DispatchState".equals(name)).toList());
    }

    private static List<Endpoint> endpointList() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        return scanner.findCandidateComponents("uz.osoncode.zeebeorch.orchestrator").stream().map(bean -> ClassUtils.resolveClassName(bean.getBeanClassName(), null))
                .flatMap(controller -> Arrays.stream(controller.getDeclaredMethods()).flatMap(method -> endpointsOf(controller, method))).toList();
    }

    private static Stream<Endpoint> endpointsOf(Class<?> controller, Method method) {
        RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
        if (mapping == null) {
            return Stream.empty();
        }
        RequestMapping base = AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class);
        String prefix = base == null ? "" : base.path()[0];
        String path = mapping.path().length == 0 ? "" : mapping.path()[0];
        // a mapping without a verb takes them all
        Stream<String> verbs = mapping.method().length == 0 ? VERBS.stream() : Arrays.stream(mapping.method()).map(verb -> verb.name().toLowerCase(Locale.ROOT));
        return verbs.map(verb -> new Endpoint(verb, MessageFormat.format("{0}{1}", prefix, path).replace("**", "{path}"), method));
    }

    private static Optional<Type> bodyOf(Endpoint endpoint) {
        return Arrays.stream(endpoint.method().getParameters()).filter(parameter -> parameter.isAnnotationPresent(RequestBody.class)).map(Parameter::getParameterizedType).findFirst();
    }

    /** @return the name of the type itself, or of what the list, page or response holds; null for none and for plain text. */
    private static String typeName(Type type) {
        if (type instanceof ParameterizedType generic) {
            return typeName(generic.getActualTypeArguments()[0]);
        }
        Class<?> plain = (Class<?>) type;
        return plain == void.class || plain == String.class ? null : plain.getSimpleName();
    }

    private static void collect(Type type, Map<String, Class<?>> found) {
        if (type instanceof ParameterizedType generic) {
            Arrays.stream(generic.getActualTypeArguments()).forEach(argument -> collect(argument, found));
        } else if (type instanceof Class<?> plain && plain.getName().startsWith("uz.osoncode") && found.putIfAbsent(plain.getSimpleName(), plain) == null && plain.isRecord()) {
            Arrays.stream(plain.getRecordComponents()).forEach(field -> collect(field.getGenericType(), found));
        }
    }

    private static String refersTo(Object part) {
        Matcher reference = Pattern.compile("#/components/schemas/(\\w+)").matcher(String.valueOf(part));
        return reference.find() ? reference.group(1) : null;
    }

    private static Map<String, Object> load() {
        try (InputStream file = OpenApiTest.class.getResourceAsStream("/openapi/control-plane.yaml")) {
            return new Yaml().load(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, Object> at(Map<String, Object> from, String... names) {
        Map<String, Object> current = from;
        for (String name : names) {
            assertThat(current).containsKey(name);
            current = asMap(current.get(name));
        }
        return current;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return (Map<String, Object>) value;
    }
}
