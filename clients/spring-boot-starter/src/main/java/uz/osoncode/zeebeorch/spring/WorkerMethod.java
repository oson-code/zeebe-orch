package uz.osoncode.zeebeorch.spring;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.text.MessageFormat;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.MethodParameter;
import org.springframework.util.ReflectionUtils;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.Job;
import uz.osoncode.zeebeorch.client.JobHandler;
import uz.osoncode.zeebeorch.client.OutcomeUnknownException;

/** A method that does the work of a job type. */
final class WorkerMethod implements JobHandler {

    private static final DefaultParameterNameDiscoverer NAMES = new DefaultParameterNameDiscoverer();

    private final Object bean;
    private final Method method;
    private final List<MethodSupport> supports;
    private final List<Function<Job, Object>> arguments;
    private final boolean autoComplete;

    /**
     * @param annotated    the method as it is written, with the annotations of its parameters.
     * @param method       the same method, as it can be called on the bean.
     * @param autoComplete whether the job is over when the method returns.
     * @param supports     in the order in which they are asked.
     * @throws IllegalStateException when the method cannot be a worker. This is found out at the start, not with the first job.
     */
    WorkerMethod(Object bean, Method annotated, Method method, boolean autoComplete, List<MethodSupport> supports) {
        this.bean = bean;
        this.method = method;
        this.autoComplete = autoComplete;
        this.supports = supports;
        supports.forEach(support -> support.check(annotated));
        if (!autoComplete) {
            requireAnswerable(annotated);
        }
        this.arguments = IntStream.range(0, annotated.getParameterCount()).mapToObj(index -> argument(new MethodParameter(annotated, index))).toList();
        ReflectionUtils.makeAccessible(method);
    }

    /** Otherwise its jobs would never end. */
    private void requireAnswerable(Method annotated) {
        if (Stream.of(annotated.getParameterTypes()).noneMatch(type -> supports.stream().anyMatch(support -> support.answers(type)))) {
            throw new IllegalStateException(MessageFormat.format("{0} has autoComplete = false, so it needs a Job or a JobClient to end its jobs with", annotated));
        }
        if (annotated.getReturnType() != void.class) {
            throw new IllegalStateException(MessageFormat.format("{0} has autoComplete = false, so nobody would get what it returns. Make it void, or remove autoComplete", annotated));
        }
    }

    private Function<Job, Object> argument(MethodParameter parameter) {
        parameter.initParameterNameDiscovery(NAMES);
        return supports.stream().map(support -> support.argument(parameter)).flatMap(Optional::stream).findFirst()
                .orElseThrow(() -> new IllegalStateException(MessageFormat.format("{0} cannot be a worker: mark its parameter {1} of type {2} with @Variable or @VariablesAsType, or take a Job", parameter.getExecutable(),
                        parameter.getParameterIndex() + 1, parameter.getParameterType().getSimpleName())));
    }

    @Override
    public Answer handle(Job job) throws Exception {
        Object[] values = arguments.stream().map(argument -> argument.apply(job)).toArray();
        try {
            Object result = method.invoke(bean, values);
            return autoComplete ? answer(result) : Answer.later();
        } catch (InvocationTargetException e) {
            return answer(e, job);
        }
    }

    private Answer answer(InvocationTargetException thrown, Job job) throws Exception {
        if (thrown.getCause() instanceof Exception cause) {
            return supports.stream().map(support -> support.answer(cause, job)).flatMap(Optional::stream).findFirst().orElseThrow(() -> cause);
        }
        // without its wrapper, so that it is not taken for an ordinary failure, after which the job would run again
        if (thrown.getCause() instanceof Error broken) {
            throw broken;
        }
        throw thrown;
    }

    /** The work is done at this point. Failing the job would repeat it, so a person has to look when the result is unusable. */
    private Answer answer(Object result) {
        if (result == null) {
            return Answer.complete();
        }
        try {
            return supports.stream().map(support -> support.answer(result)).flatMap(Optional::stream).findFirst().orElseThrow();
        } catch (RuntimeException e) {
            throw new OutcomeUnknownException(MessageFormat.format("the work is done, but its result of type {0} cannot be sent as variables", result.getClass().getSimpleName()), e);
        }
    }
}
