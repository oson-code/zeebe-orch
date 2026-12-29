package uz.osoncode.zeebeorch.runtime.job;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.runtime.exception.HostCallException;

class JobCallsTest {

    private final JobContext context = new JobContext(null, null, null);

    @Test
    void shouldReturnTheResult_whenTheOperationWorks() {
        assertThat(calls((job, arguments) -> Map.of("got", arguments.get("x").asInt())).call("test", "{\"x\":1}")).isEqualTo("{\"ok\":true,\"value\":{\"got\":1}}");
    }

    @Test
    void shouldHideSecretsAndTellTheOutcome_whenTheOperationFails() {
        JsonNode answer = JsonMapper.shared().readTree(calls((job, arguments) -> {
            throw new HostCallException("HttpFailed", "no answer for key s3cr3t", true, null);
        }).call("test", "{}"));

        assertThat(answer.get("ok").asBoolean()).isFalse();
        assertThat(answer.get("message").asString()).isEqualTo("no answer for key ***KEY***");
        assertThat(answer.get("outcomeUnknown").asBoolean()).isTrue();
    }

    @Test
    void shouldNotTellWhatIsInside_whenTheHostHasABug() {
        assertThat(calls((job, arguments) -> {
            throw new IllegalStateException("jdbc:postgresql://internal");
        }).call("test", "{}")).contains("HostFailure").doesNotContain("internal");
    }

    @Test
    void shouldRefuse_whenTheCallMakesNoSense() {
        JobCalls calls = calls((job, arguments) -> null);

        assertThat(calls.call("other", "{}")).contains("Unsupported");
        assertThat(calls.call("test", "not json")).contains("BadArguments");
    }

    @Test
    void shouldRefuseFurtherCalls_afterTheJobWasStopped() {
        JobCalls calls = calls((job, arguments) -> null);
        calls.abort();

        assertThat(calls.call("test", "{}")).contains("Stopped");
    }

    private JobCalls calls(BiFunction<JobContext, JsonNode, Object> work) {
        HostOperation operation = new HostOperation() {
            @Override
            public String name() {
                return "test";
            }

            @Override
            public Object run(JobContext job, JsonNode arguments) {
                return work.apply(job, arguments);
            }
        };
        return new JobCalls(Map.of("test", operation), context, new Redactor(Map.of("KEY", "s3cr3t")), JsonMapper.shared());
    }
}
