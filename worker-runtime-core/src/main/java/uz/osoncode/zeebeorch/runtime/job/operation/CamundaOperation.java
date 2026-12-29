package uz.osoncode.zeebeorch.runtime.job.operation;

import java.text.MessageFormat;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.client.CamundaApi;
import uz.osoncode.zeebeorch.client.RefusedException;
import uz.osoncode.zeebeorch.client.UnreachableException;
import uz.osoncode.zeebeorch.runtime.exception.HostCallException;
import uz.osoncode.zeebeorch.runtime.job.HostOperation;
import uz.osoncode.zeebeorch.runtime.job.JobContext;

/** Calls Camunda through the orchestrator, which checks the permissions of the version. */
@Component
@RequiredArgsConstructor
public class CamundaOperation implements HostOperation {

    private final JsonMapper json;

    /**
     * What the code sends.
     *
     * @param search         whether a POST only reads.
     * @param idempotencyKey names a command; null for one made from the job and the number of the command.
     */
    record Call(String method, String path, Object body, Boolean search, String idempotencyKey) {
    }

    @Override
    public String name() {
        return "camunda";
    }

    @Override
    public Object run(JobContext context, JsonNode arguments) {
        Call call = json.treeToValue(arguments, Call.class);
        CamundaApi camunda = context.job().camunda();
        try {
            if ("GET".equals(call.method())) {
                return camunda.get(call.path(), JsonNode.class);
            }
            if (Boolean.TRUE.equals(call.search())) {
                return camunda.search(call.path(), call.body(), JsonNode.class);
            }
            return camunda.command(keyOf(context, call), call.method(), call.path(), call.body(), JsonNode.class);
        } catch (RefusedException e) {
            throw new HostCallException("CamundaRefused", e.getMessage(), e.code() == ErrorCode.OUTCOME_UNKNOWN, e.status());
        } catch (UnreachableException e) {
            boolean command = !"GET".equals(call.method()) && !Boolean.TRUE.equals(call.search());
            throw new HostCallException("CamundaUnreachable", e.getMessage(), command, null);
        }
    }

    /** The same in every run of the job, so that a repeated run gets the first answer instead of doing it again. */
    private static String keyOf(JobContext context, Call call) {
        int number = context.nextCommand();
        return call.idempotencyKey() == null ? MessageFormat.format("{0}:camunda:{1}", context.job().idempotencyKey(), String.valueOf(number)) : call.idempotencyKey();
    }
}
