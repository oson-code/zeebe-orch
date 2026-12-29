package uz.osoncode.zeebeorch.runtime.sandbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import uz.osoncode.zeebeorch.runtime.exception.SandboxKilledException;

class LimitedRunTest {

    private static final ContextKey<String> TRACE = ContextKey.named("trace");

    @AfterEach
    void clear() {
        MDC.clear();
    }

    @Test
    void shouldLogAndTraceAsItsCaller_whenItRunsOnAnotherThread() throws InterruptedException {
        MDC.put("dispatchId", "d1");
        try (Scope ignored = Context.current().with(TRACE, "t1").makeCurrent()) {
            List<String> seen = LimitedRun.run("job", Duration.ofSeconds(5), () -> List.of(Thread.currentThread().getName(), MDC.get("dispatchId"), Context.current().get(TRACE)));

            assertThat(seen).containsExactly("job", "d1", "t1");
        }
    }

    @Test
    void shouldStopWaiting_whenTheWorkTakesTooLong() {
        assertThatThrownBy(() -> LimitedRun.run("job", Duration.ofMillis(50), () -> {
            Thread.sleep(Duration.ofSeconds(30));
            return null;
        })).isInstanceOf(SandboxKilledException.class).hasMessageContaining("longer");
    }
}
