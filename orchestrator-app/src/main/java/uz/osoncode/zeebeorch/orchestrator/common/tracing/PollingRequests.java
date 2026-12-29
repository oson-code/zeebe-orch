package uz.osoncode.zeebeorch.orchestrator.common.tracing;

import io.micrometer.tracing.exporter.FinishedSpan;
import io.micrometer.tracing.exporter.SpanExportingPredicate;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Keeps requests that repeat every few seconds out of the traces, where they would bury the jobs. Failed ones stay. */
@Component
public class PollingRequests implements SpanExportingPredicate {

    private static final Set<String> NAMES = Set.of("http get /v1/runtime/assignments", "http post /v1/runtime/builds/claim", "http post /v1/workers/{id}/heartbeat");

    @Override
    public boolean isExportable(FinishedSpan span) {
        return span.getError() != null || !NAMES.contains(span.getName());
    }
}
