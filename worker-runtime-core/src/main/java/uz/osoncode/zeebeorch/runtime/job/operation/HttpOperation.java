package uz.osoncode.zeebeorch.runtime.job.operation;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.runtime.egress.EgressClient;
import uz.osoncode.zeebeorch.runtime.egress.EgressPolicy;
import uz.osoncode.zeebeorch.runtime.egress.EgressRequest;
import uz.osoncode.zeebeorch.runtime.egress.EgressResponse;
import uz.osoncode.zeebeorch.runtime.exception.EgressFailedException;
import uz.osoncode.zeebeorch.runtime.exception.EgressRefusedException;
import uz.osoncode.zeebeorch.runtime.exception.HostCallException;
import uz.osoncode.zeebeorch.runtime.job.HostOperation;
import uz.osoncode.zeebeorch.runtime.job.JobContext;

/** Calls the outside, within the allowed hosts of the version. */
@Component
@RequiredArgsConstructor
public class HttpOperation implements HostOperation {

    private final EgressClient egress;
    private final JsonMapper json;
    private final MeterRegistry metrics;

    @Override
    public String name() {
        return "http";
    }

    @Override
    public Object run(JobContext context, JsonNode arguments) {
        EgressRequest request = json.treeToValue(arguments, EgressRequest.class);
        try {
            EgressResponse response = egress.send(new EgressPolicy(context.version().egressAllowlist()), request, context::started);
            count("ANSWERED");
            return response;
        } catch (EgressRefusedException e) {
            count("REFUSED");
            throw HostCallException.harmless("HttpRefused", e.getMessage());
        } catch (EgressFailedException e) {
            count("FAILED");
            throw new HostCallException("HttpFailed", e.getMessage(), e.maybeSent(), null);
        }
    }

    private void count(String result) {
        metrics.counter("zeebe.orch.runtime.http.calls", "result", result).increment();
    }
}
