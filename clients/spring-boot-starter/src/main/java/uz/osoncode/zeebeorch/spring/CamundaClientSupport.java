package uz.osoncode.zeebeorch.spring;

import io.camunda.client.CamundaClient;
import io.camunda.client.api.response.ActivatedJob;
import io.camunda.client.api.response.UserTaskProperties;
import io.camunda.client.api.worker.JobClient;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.core.MethodParameter;
import uz.osoncode.zeebeorch.client.Job;

/** The types of Camunda's Java client in worker methods. */
final class CamundaClientSupport implements MethodSupport {

    private final Map<Class<?>, Function<Job, Object>> types;

    CamundaClientSupport(Values values, CamundaGateway gateway) {
        types = Map.of(ActivatedJob.class, job -> new CamundaJob(job, values), UserTaskProperties.class, job -> CamundaJob.userTask(job, values), JobClient.class, job -> new CamundaJobClient(job, values),
                CamundaClient.class, job -> CamundaClientOfJob.of(gateway::client, new CamundaJobClient(job, values)));
    }

    @Override
    public boolean answers(Class<?> parameter) {
        return parameter == JobClient.class || parameter == CamundaClient.class;
    }

    @Override
    public Optional<Function<Job, Object>> argument(MethodParameter parameter) {
        return Optional.ofNullable(types.get(parameter.getParameterType()));
    }
}
