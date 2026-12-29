package uz.osoncode.zeebeorch.orchestrator.common.tracing;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Spans that belong to one job, whichever thread or replica works on it. Attributes never hold variables or tokens. */
@Component
@RequiredArgsConstructor
public class JobTracing {

    private static final String TRACEPARENT = "traceparent";

    private final Tracer tracer;
    private final Propagator propagator;

    /** Runs work in a span that starts a trace of its own. */
    public <T> T inNewTrace(String name, Map<String, String> attributes, Function<String, T> work) {
        return run(tracer.spanBuilder().setNoParent().name(name), attributes, work);
    }

    /** Runs work in a span that continues the trace of a job. */
    public <T> T inTraceOf(String traceparent, String name, Map<String, String> attributes, Supplier<T> work) {
        Span.Builder builder = traceparent == null ? tracer.spanBuilder() : propagator.extract(Map.of(TRACEPARENT, traceparent), Map::get);
        return run(builder.name(name), attributes, ignored -> work.get());
    }

    private <T> T run(Span.Builder builder, Map<String, String> attributes, Function<String, T> work) {
        attributes.forEach(builder::tag);
        Span span = builder.start();
        try (Tracer.SpanInScope ignored = tracer.withSpan(span)) {
            return work.apply(traceparent(span));
        } catch (RuntimeException e) {
            span.error(e);
            throw e;
        } finally {
            span.end();
        }
    }

    private String traceparent(Span span) {
        Map<String, String> carrier = new HashMap<>();
        propagator.inject(span.context(), carrier, Map::put);
        return carrier.get(TRACEPARENT);
    }
}
