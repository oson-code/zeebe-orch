package uz.osoncode.zeebeorch.runtime.scala.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.runtime.scala.sandbox.TestSandbox;

@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class ScalaCompilerTest {

    private static final TestSandbox SANDBOX = new TestSandbox();

    private final ScalaCompiler compiler = new ScalaCompiler(SANDBOX.programs, SANDBOX.properties, JsonMapper.shared());

    @AfterAll
    static void stop() throws IOException {
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(SANDBOX.leftOvers()).isEmpty());
        SANDBOX.close();
    }

    @Test
    void shouldExplainMistakes_withTheirPlace() throws InterruptedException {
        ScalaCompiler.Compiled result = compiler.compile("""
                import zeebeorch.*
                object Pay extends Worker:
                  def handle(job: Job, ctx: Ctx): Answer = complte()
                """, List.of());

        assertThat(result.artifact()).isNull();
        assertThat(result.log()).contains("Worker.scala:3:44: error").contains("complte");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"object Nothing|There is no worker", "'import zeebeorch.*; object A extends Worker { def handle(job: Job, ctx: Ctx) = complete() }; object B extends Worker { def handle(job: Job, ctx: Ctx) = complete() }'|a version runs only one: A, B",
            "import zeebeorch.*; abstract class A extends Worker|There is no worker"})
    void shouldAskForExactlyOneWorker(String source, String expected) throws InterruptedException {
        ScalaCompiler.Compiled result = compiler.compile(source, List.of());

        assertThat(result.artifact()).isNull();
        assertThat(result.log()).contains(expected);
    }
}
