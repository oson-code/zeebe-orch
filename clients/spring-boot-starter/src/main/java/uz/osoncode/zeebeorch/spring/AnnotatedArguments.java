package uz.osoncode.zeebeorch.spring;

import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.MergedAnnotation;
import org.springframework.core.annotation.MergedAnnotations;
import org.springframework.util.StringUtils;
import uz.osoncode.zeebeorch.client.Job;

/** Fills parameters by their annotation: ours, or Camunda's of the same name. Camunda's are found by name, so its library is not needed. */
final class AnnotatedArguments {

    static final String CAMUNDA = "io.camunda.client.annotation";

    private static final List<String> PACKAGES = List.of(Variable.class.getPackageName(), CAMUNDA);
    private static final Map<String, Function<Job, Object>> VALUES = Map.of(
            VariablesAsType.class.getSimpleName(), Job::variables,
            CustomHeaders.class.getSimpleName(), Job::headers,
            JobKey.class.getSimpleName(), Job::key,
            ProcessInstanceKey.class.getSimpleName(), job -> job.details().processInstanceKey(),
            RootProcessInstanceKey.class.getSimpleName(), job -> job.details().rootProcessInstanceKey(),
            ElementInstanceKey.class.getSimpleName(), job -> job.details().elementInstanceKey(),
            ProcessDefinitionKey.class.getSimpleName(), job -> job.details().processDefinitionKey());

    private final Values values;

    AnnotatedArguments(Values values) {
        this.values = values;
    }

    Optional<Function<Job, Object>> find(MethodParameter parameter) {
        MergedAnnotations annotations = MergedAnnotations.from(parameter.getParameter());
        Optional<Function<Job, Object>> variable = names(Variable.class.getSimpleName()).map(annotations::get).filter(MergedAnnotation::isPresent).findFirst().map(found -> variable(parameter, found));
        return variable.or(() -> VALUES.entrySet().stream().filter(entry -> names(entry.getKey()).anyMatch(annotations::isPresent)).findFirst()
                .map(entry -> converted(parameter, entry.getKey(), entry.getValue())));
    }

    private static Stream<String> names(String annotation) {
        return PACKAGES.stream().map(name -> MessageFormat.format("{0}.{1}", name, annotation));
    }

    private Function<Job, Object> variable(MethodParameter parameter, MergedAnnotation<?> annotation) {
        String name = name(parameter, annotation);
        boolean optional = annotation.getBoolean("optional") && !parameter.getParameterType().isPrimitive();
        return job -> {
            Object value = job.variables().get(name);
            if (value == null && !optional) {
                throw new IllegalArgumentException(MessageFormat.format("the variable ''{0}'' is missing", name));
            }
            return value == null ? null : values.read(MessageFormat.format("the variable ''{0}''", name), value, parameter.getGenericParameterType());
        };
    }

    private Function<Job, Object> converted(MethodParameter parameter, String annotation, Function<Job, Object> value) {
        return job -> {
            Object found = value.apply(job);
            if (found == null && parameter.getParameterType().isPrimitive()) {
                throw new IllegalArgumentException(MessageFormat.format("Camunda did not tell the {0}, so the parameter cannot be a {1}", annotation, parameter.getParameterType()));
            }
            return found == null ? null : values.read(annotation, found, parameter.getGenericParameterType());
        };
    }

    /** @return the name that the annotation gives, or else that of the parameter. */
    static String name(MethodParameter parameter, MergedAnnotation<?> annotation) {
        return Stream.of(annotation.getString("name"), annotation.getString("value"), Objects.toString(parameter.getParameterName(), "")).filter(StringUtils::hasText).findFirst()
                .orElseThrow(() -> new IllegalStateException(MessageFormat.format("{0} needs a name for parameter {1}: compile with -parameters, or name the variable in the annotation",
                        parameter.getExecutable(), parameter.getParameterIndex() + 1)));
    }
}
