package uz.osoncode.zeebeorch.spring;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.core.annotation.AliasFor;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.Job;

/**
 * Makes a method of a Spring bean the worker for a job type.
 *
 * <p>The method can take, in any order, a {@link Job} and parameters marked with {@link Variable}, {@link VariablesAsType},
 * {@link CustomHeaders} or one of the key annotations. It returns an {@link Answer}, a map of variables, any object whose
 * properties become variables, a text with a JSON object, or nothing.
 *
 * <p>Methods written for Camunda's {@code @JobWorker} work too. With Camunda's libraries on the class path, a method can take
 * an {@code ActivatedJob}, a {@code JobClient} or a {@code CamundaClient}, use Camunda's own parameter annotations, throw a
 * {@code CamundaError}, and return Camunda's result functions or new documents. All of it goes through the orchestrator.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface ZeebeOrchWorker {

    /** @return the BPMN job type; the name of the method unless set. Placeholders such as {@code ${payments.job-type}} work. */
    @AliasFor("type")
    String value() default "";

    /** @return the same as {@link #value()}. */
    @AliasFor("value")
    String type() default "";

    /** @return how many jobs to work on at once. */
    int concurrency() default 8;

    /**
     * Whether the job is over when the method returns. With false, the method only starts the work, and the job goes on until
     * {@link Job#answer} or a command of Camunda's {@code JobClient} ends it, from any thread and without a time limit. An
     * exception that the method throws still ends it.
     *
     * @return whether what the method returns is the answer.
     */
    boolean autoComplete() default true;
}
