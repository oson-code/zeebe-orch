package uz.osoncode.zeebeorch.spring;

import io.camunda.client.api.command.CompleteAdHocSubProcessResultStep1;
import io.camunda.client.api.command.CompleteJobCommandStep1;
import io.camunda.client.api.command.CompleteJobResult;
import io.camunda.client.api.command.CompleteUserTaskJobResultStep1;
import io.camunda.client.api.response.CompleteJobResponse;
import java.util.function.Function;
import uz.osoncode.zeebeorch.api.answer.Completion;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.Job;

/** Finishes a job. */
final class CamundaCompleteCommand extends CamundaAnswerCommand<CompleteJobCommandStep1, CompleteJobResponse> implements CompleteJobCommandStep1 {

    private String businessId;
    private CamundaTaskResult task;
    private CamundaAdHocResult adHoc;

    CamundaCompleteCommand(Job job, Values values) {
        super(job, values);
    }

    @Override
    CompleteJobCommandStep1 self() {
        return this;
    }

    @Override
    Answer answer() {
        return Answer.complete(new Completion(variables(), businessId, task == null ? null : task.result(), adHoc == null ? null : adHoc.result()));
    }

    @Override
    CompleteJobResponse response() {
        return new CompleteJobResponse() { };
    }

    @Override
    public CompleteJobCommandStep1 withResult(Function<CompleteJobCommandJobResultStep, CompleteJobResult> choice) {
        choice.apply(new Results());
        return this;
    }

    @Override
    public CompleteJobCommandStep1 withBusinessId(String id) {
        businessId = id;
        return this;
    }

    /** Changes nothing: only the orchestrator holds the lease in Zeebe. */
    @Override
    public CompleteJobCommandStep1 withJobLeaseToken(String token) {
        return this;
    }

    @Override
    public CompleteJobCommandStep1 useRest() {
        return this;
    }

    @Override
    public CompleteJobCommandStep1 useGrpc() {
        return this;
    }

    /** The results of the special kinds of jobs. */
    private final class Results implements CompleteJobCommandJobResultStep {

        @Override
        public CompleteUserTaskJobResultStep1 forUserTask() {
            task = new CamundaTaskResult();
            return task;
        }

        @Override
        public CompleteAdHocSubProcessResultStep1 forAdHocSubProcess() {
            adHoc = new CamundaAdHocResult(values());
            return adHoc;
        }
    }
}
