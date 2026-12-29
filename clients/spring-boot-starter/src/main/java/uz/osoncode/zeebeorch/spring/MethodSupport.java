package uz.osoncode.zeebeorch.spring;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.core.MethodParameter;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.Job;

/** What worker methods may take, return and throw. Several of them are asked in turn, and the first that knows an item handles it. */
interface MethodSupport {

    /** @throws IllegalStateException when the method uses something that cannot work. */
    default void check(Method method) {
    }

    /** @return how to get the value of a parameter from a job. */
    default Optional<Function<Job, Object>> argument(MethodParameter parameter) {
        return Optional.empty();
    }

    /** @return whether the method can answer the job through a parameter of this type. */
    default boolean answers(Class<?> parameter) {
        return false;
    }

    /** @param result what the method returned, never null. */
    default Optional<Answer> answer(Object result) {
        return Optional.empty();
    }

    /** @param error what the method threw. */
    default Optional<Answer> answer(Exception error, Job job) {
        return Optional.empty();
    }
}
