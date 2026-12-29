package uz.osoncode.zeebeorch.runtime.job;

import java.text.MessageFormat;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.runtime.exception.HostCallException;
import uz.osoncode.zeebeorch.runtime.sandbox.HostCalls;

/** Carries out host calls for one job. */
@Slf4j
@RequiredArgsConstructor
public final class JobCalls implements HostCalls {

    private final Map<String, HostOperation> operations;
    private final JobContext context;
    private final Redactor redactor;
    private final JsonMapper json;

    /** The answer to a call that worked. */
    private record Done(boolean ok, Object value) {
    }

    /** The answer to a call that did not. */
    private record Failed(boolean ok, String type, String message, boolean outcomeUnknown, Integer status) {
    }

    @Override
    public String call(String operation, String argumentsJson) {
        return json.writeValueAsString(answer(operation, argumentsJson));
    }

    @Override
    public void abort() {
        context.abort();
    }

    private Object answer(String operation, String argumentsJson) {
        try {
            context.requireRunning();
            HostOperation wanted = operations.get(operation);
            if (wanted == null) {
                throw HostCallException.harmless("Unsupported", MessageFormat.format("there is no operation {0}", operation));
            }
            return new Done(true, wanted.run(context, json.readTree(argumentsJson)));
        } catch (HostCallException e) {
            return new Failed(false, e.type(), redactor.clean(e.getMessage()), e.outcomeUnknown(), e.status());
        } catch (JacksonException e) {
            return new Failed(false, "BadArguments", MessageFormat.format("the arguments of {0} have the wrong form", operation), false, null);
        } catch (RuntimeException e) {
            // the code must not see what is inside the host
            log.error("a host call failed: operation={}", operation, e);
            return new Failed(false, "HostFailure", MessageFormat.format("{0} failed inside the runtime", operation), true, null);
        }
    }
}
