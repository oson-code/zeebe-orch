package uz.osoncode.zeebeorch.spring;

import io.camunda.client.api.CamundaFuture;
import io.camunda.client.api.command.CommandWithVariables;
import io.camunda.client.api.command.FinalCommandStep;
import io.camunda.client.api.command.JobCallbackFinalCommandStep;
import java.io.InputStream;
import java.time.Duration;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.Job;

/**
 * A command that ends a job. It goes to the orchestrator as the answer of the job.
 *
 * @param <S> the command itself.
 * @param <R> Camunda's response to it.
 */
abstract class CamundaAnswerCommand<S, R> implements CommandWithVariables<S>, JobCallbackFinalCommandStep<R> {

    private final Job job;
    private final Values values;
    private Map<String, Object> variables;

    CamundaAnswerCommand(Job job, Values values) {
        this.job = job;
        this.values = values;
    }

    abstract S self();

    abstract Answer answer();

    abstract R response();

    Values values() {
        return values;
    }

    /** @return the variables, or null when none were set. */
    Map<String, Object> variables() {
        return variables;
    }

    private S take(Map<String, Object> all) {
        variables = all;
        return self();
    }

    @Override
    public S variables(String json) {
        return take(values.parse(json));
    }

    @Override
    public S variables(Object object) {
        return take(values.properties(object));
    }

    @Override
    public S variables(InputStream json) {
        return take(values.parse(Values.text(json)));
    }

    @Override
    public S variables(Map<String, Object> all) {
        return take(all);
    }

    /** Replaces the others, as Camunda's own command does. */
    @Override
    public S variable(String name, Object value) {
        return take(Collections.singletonMap(name, value));
    }

    /** Changes nothing: the answer is repeated until the orchestrator has it. */
    @Override
    public FinalCommandStep<R> requestTimeout(Duration timeout) {
        return this;
    }

    @Override
    public CamundaFuture<R> send() {
        return CamundaAnswerFuture.of(give(), this::response);
    }

    /** Camunda's commands tell about every problem through their future. */
    private CompletableFuture<Void> give() {
        try {
            return job.answer(answer());
        } catch (IllegalStateException e) {
            return CompletableFuture.failedFuture(e);
        }
    }
}
