package uz.osoncode.zeebeorch.runtime.js.sandbox;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.runtime.exception.HostCallException;
import uz.osoncode.zeebeorch.runtime.sandbox.HostCalls;

/** Stands in for the host: notes what the code asks for and gives prepared answers. */
class FakeHost implements HostCalls {

    /** One call. */
    record Call(String operation, JsonNode arguments) {
    }

    final List<Call> calls = Collections.synchronizedList(new ArrayList<>());
    final Map<String, Object> steps = new ConcurrentHashMap<>();
    private final Map<String, Function<JsonNode, Object>> answers = new HashMap<>();
    private final CountDownLatch aborted = new CountDownLatch(1);

    FakeHost() {
        on("log", arguments -> null);
        on("sleep", arguments -> null);
        on("cancelled", arguments -> false);
        on("random", arguments -> Base64.getEncoder().encodeToString(new byte[arguments.get("bytes").asInt()]));
        on("once.begin", arguments -> steps.containsKey(nameOf(arguments)) ? Map.of("alreadyDone", true, "result", steps.get(nameOf(arguments))) : Map.of("alreadyDone", false));
        on("once.finish", arguments -> steps.put(nameOf(arguments), arguments.get("result")));
        on("once.release", arguments -> null);
    }

    FakeHost on(String operation, Function<JsonNode, Object> answer) {
        answers.put(operation, answer);
        return this;
    }

    FakeHost failing(String operation, boolean outcomeUnknown) {
        return on(operation, arguments -> {
            throw new HostCallException("HttpFailed", "no answer", outcomeUnknown, null);
        });
    }

    /** Blocks until the sandbox stops the code. */
    Object hang() {
        try {
            aborted.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return null;
    }

    List<String> operations() {
        return calls.stream().map(Call::operation).toList();
    }

    List<String> logged() {
        return calls.stream().filter(call -> call.operation().equals("log")).map(call -> call.arguments().get("message").asString()).toList();
    }

    @Override
    public String call(String operation, String argumentsJson) {
        JsonMapper json = JsonMapper.shared();
        JsonNode arguments = json.readTree(argumentsJson);
        calls.add(new Call(operation, arguments));
        try {
            Map<String, Object> answer = new HashMap<>(Map.of("ok", true));
            answer.put("value", answers.get(operation).apply(arguments));
            return json.writeValueAsString(answer);
        } catch (HostCallException e) {
            return json.writeValueAsString(Map.of("ok", false, "type", e.type(), "message", e.getMessage(), "outcomeUnknown", e.outcomeUnknown()));
        }
    }

    @Override
    public void abort() {
        aborted.countDown();
    }

    private static String nameOf(JsonNode arguments) {
        return arguments.get("name").asString();
    }
}
