package uz.osoncode.zeebeorch.orchestrator.common.tracing;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.tracing.test.simple.SimpleSpan;
import org.junit.jupiter.api.Test;

class PollingRequestsTest {

    private final PollingRequests requests = new PollingRequests();

    @Test
    void shouldLeaveOutARequest_whenItOnlyAsksForWork() {
        assertThat(requests.isExportable(new SimpleSpan().name("http post /v1/runtime/builds/claim"))).isFalse();
    }

    @Test
    void shouldKeepTheRequest_whenItFailedOrDoesSomething() {
        assertThat(requests.isExportable(new SimpleSpan().name("http post /v1/runtime/builds/claim").error(new IllegalStateException("no database")))).isTrue();
        assertThat(requests.isExportable(new SimpleSpan().name("http post /v1/leases/{dispatchId}/complete"))).isTrue();
    }
}
