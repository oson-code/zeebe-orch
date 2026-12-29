package uz.osoncode.zeebeorch.spring;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.text.MessageFormat;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Future;
import java.util.function.Function;
import org.springframework.beans.BeanUtils;
import org.springframework.core.MethodParameter;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.CamundaApi;
import uz.osoncode.zeebeorch.client.Job;
import uz.osoncode.zeebeorch.transport.envelope.JobDetails;
import uz.osoncode.zeebeorch.transport.envelope.JobEnvelope;

/** What works without Camunda's libraries. */
final class StandardSupport implements MethodSupport {

    private static final Map<Class<?>, Function<Job, Object>> TYPES = Map.of(Job.class, job -> job, JobDetails.class, Job::details, JobEnvelope.class, Job::envelope, CamundaApi.class, Job::camunda);
    /** They have no properties that could become variables. */
    private static final List<Class<?>> NOT_RETURNABLE = List.of(Collection.class, Future.class, Optional.class);

    private final AnnotatedArguments annotated;
    private final Values values;
    /** How each kind of return value becomes an answer. The first that fits is used. */
    private final Map<Class<?>, Function<Object, Answer>> answers = new LinkedHashMap<>();

    StandardSupport(Values values) {
        this.annotated = new AnnotatedArguments(values);
        this.values = values;
        answers.put(Answer.class, Answer.class::cast);
        answers.put(CharSequence.class, result -> Answer.complete(values.parse(result.toString())));
        answers.put(InputStream.class, result -> Answer.complete(values.parse(Values.text((InputStream) result))));
        answers.put(Object.class, result -> Answer.complete(values.properties(result)));
    }

    /** Checked at the start, because at the end the work would be done and its result lost. */
    @Override
    public void check(Method method) {
        Class<?> type = method.getReturnType();
        boolean text = CharSequence.class.isAssignableFrom(type);
        if (type.isArray() || BeanUtils.isSimpleValueType(type) && !text || NOT_RETURNABLE.stream().anyMatch(kind -> kind.isAssignableFrom(type))) {
            throw new IllegalStateException(MessageFormat.format("{0} returns {1}, which has no properties to use as process variables. Return a map or an object instead", method, type.getSimpleName()));
        }
    }

    @Override
    public Optional<Function<Job, Object>> argument(MethodParameter parameter) {
        return annotated.find(parameter).or(() -> Optional.ofNullable(TYPES.get(parameter.getParameterType())));
    }

    @Override
    public boolean answers(Class<?> parameter) {
        return parameter == Job.class;
    }

    @Override
    public Optional<Answer> answer(Object result) {
        return answers.entrySet().stream().filter(entry -> entry.getKey().isInstance(result)).findFirst().map(entry -> entry.getValue().apply(result));
    }
}
