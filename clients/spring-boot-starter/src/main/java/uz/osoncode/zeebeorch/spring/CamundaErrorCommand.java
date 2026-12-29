package uz.osoncode.zeebeorch.spring;

import io.camunda.client.api.command.ThrowErrorCommandStep1;
import io.camunda.client.api.command.ThrowErrorCommandStep1.ThrowErrorCommandStep2;
import io.camunda.client.api.response.ThrowErrorResponse;
import uz.osoncode.zeebeorch.api.answer.BusinessError;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.Job;

/** Ends a job in an error event of its process. */
final class CamundaErrorCommand extends CamundaAnswerCommand<ThrowErrorCommandStep2, ThrowErrorResponse> implements ThrowErrorCommandStep1, ThrowErrorCommandStep2 {

    private String code;
    private String message;

    CamundaErrorCommand(Job job, Values values) {
        super(job, values);
    }

    @Override
    ThrowErrorCommandStep2 self() {
        return this;
    }

    @Override
    Answer answer() {
        return Answer.error(new BusinessError(code, message, variables()));
    }

    @Override
    ThrowErrorResponse response() {
        return new ThrowErrorResponse() { };
    }

    @Override
    public ThrowErrorCommandStep2 errorCode(String errorCode) {
        code = errorCode;
        return this;
    }

    @Override
    public ThrowErrorCommandStep2 errorMessage(String text) {
        message = text;
        return this;
    }

    /** Changes nothing: only the orchestrator holds the lease in Zeebe. */
    @Override
    public ThrowErrorCommandStep2 withJobLeaseToken(String token) {
        return this;
    }

    @Override
    public ThrowErrorCommandStep1 useRest() {
        return this;
    }

    @Override
    public ThrowErrorCommandStep1 useGrpc() {
        return this;
    }
}
