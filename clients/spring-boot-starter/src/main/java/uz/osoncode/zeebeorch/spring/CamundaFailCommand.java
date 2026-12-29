package uz.osoncode.zeebeorch.spring;

import io.camunda.client.api.command.FailJobCommandStep1;
import io.camunda.client.api.command.FailJobCommandStep1.FailJobCommandStep2;
import io.camunda.client.api.response.FailJobResponse;
import java.time.Duration;
import uz.osoncode.zeebeorch.api.answer.Failure;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.Job;

/** Reports a technical failure. */
final class CamundaFailCommand extends CamundaAnswerCommand<FailJobCommandStep2, FailJobResponse> implements FailJobCommandStep1, FailJobCommandStep2 {

    private int retries;
    private Long backoffMillis;
    private String message;

    CamundaFailCommand(Job job, Values values) {
        super(job, values);
    }

    @Override
    FailJobCommandStep2 self() {
        return this;
    }

    @Override
    Answer answer() {
        return Answer.fail(new Failure(retries, backoffMillis, message, variables()));
    }

    @Override
    FailJobResponse response() {
        return new FailJobResponse() { };
    }

    @Override
    public FailJobCommandStep2 retries(int left) {
        retries = left;
        return this;
    }

    @Override
    public FailJobCommandStep2 retryBackoff(Duration backoff) {
        backoffMillis = backoff.toMillis();
        return this;
    }

    @Override
    public FailJobCommandStep2 errorMessage(String text) {
        message = text;
        return this;
    }

    /** Changes nothing: only the orchestrator holds the lease in Zeebe. */
    @Override
    public FailJobCommandStep2 withJobLeaseToken(String token) {
        return this;
    }

    @Override
    public FailJobCommandStep1 useRest() {
        return this;
    }

    @Override
    public FailJobCommandStep1 useGrpc() {
        return this;
    }
}
