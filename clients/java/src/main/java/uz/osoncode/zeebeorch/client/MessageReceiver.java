package uz.osoncode.zeebeorch.client;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapGetter;
import java.text.MessageFormat;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.api.lease.Lease;
import uz.osoncode.zeebeorch.transport.adapter.InboundMessage;
import uz.osoncode.zeebeorch.transport.adapter.MessageHandler;
import uz.osoncode.zeebeorch.transport.envelope.DeliveryMode;
import uz.osoncode.zeebeorch.transport.envelope.EnvelopeCodec;
import uz.osoncode.zeebeorch.transport.envelope.JobEnvelope;
import uz.osoncode.zeebeorch.transport.exception.EnvelopeFormatException;

/** Turns broker messages into jobs. */
final class MessageReceiver implements MessageHandler {

    private static final Logger log = LoggerFactory.getLogger(MessageReceiver.class);
    private static final TextMapGetter<JobEnvelope> TRACE = new TraceHeaders();

    private final String workerId;
    private final JobHandler handler;
    private final JobHandler shadowHandler;
    private final LeaseCalls calls;
    private final CamundaApi camunda;
    private final JsonMapper json;
    private final EnvelopeCodec codec = new EnvelopeCodec();
    private final Tracer tracer = GlobalOpenTelemetry.getTracer("uz.osoncode.zeebeorch.client");

    MessageReceiver(String workerId, WorkerBuilder worker, LeaseCalls calls, CamundaApi camunda, JsonMapper json) {
        this.workerId = workerId;
        this.handler = worker.handler();
        this.shadowHandler = worker.shadowHandler();
        this.calls = calls;
        this.camunda = camunda;
        this.json = json;
    }

    /** Reads the trace that the envelope belongs to. */
    private static final class TraceHeaders implements TextMapGetter<JobEnvelope> {

        @Override
        public Iterable<String> keys(JobEnvelope envelope) {
            return List.of(EnvelopeCodec.HEADER_TRACEPARENT, EnvelopeCodec.HEADER_TRACESTATE);
        }

        @Override
        public String get(JobEnvelope envelope, String key) {
            return EnvelopeCodec.HEADER_TRACEPARENT.equals(key) ? envelope.traceparent() : envelope.tracestate();
        }
    }

    @Override
    public void handle(InboundMessage message, Runnable confirm) {
        JobEnvelope envelope;
        try {
            envelope = codec.decode(message.body());
        } catch (EnvelopeFormatException e) {
            // it would fail again every time. The orchestrator sends the job anew, because nobody claims it
            log.error("dropping a message that is not a job", e);
            confirm.run();
            return;
        }
        Context parent = W3CTraceContextPropagator.getInstance().extract(Context.root(), envelope, TRACE);
        Span span = tracer.spanBuilder(MessageFormat.format("run {0}", envelope.jobType())).setSpanKind(SpanKind.CONSUMER).setParent(parent)
                .setAttribute("zeebe.job_key", envelope.jobKey()).setAttribute("zeebe_orch.dispatch_id", envelope.dispatchId().toString()).startSpan();
        try (Scope ignored = span.makeCurrent()) {
            run(envelope, confirm);
        } finally {
            span.end();
        }
    }

    private void run(JobEnvelope envelope, Runnable confirm) {
        Lease lease = new Lease(workerId, UUID.randomUUID().toString(), envelope.leaseToken(), envelope.fencingEpoch());
        Job job = new Job(envelope, lease, calls, camunda, json);
        if (envelope.mode() == DeliveryMode.SHADOW) {
            confirm.run();
            runCopy(job);
        } else {
            new JobRun(job, calls, handler).run(confirm);
        }
    }

    private void runCopy(Job job) {
        try {
            shadowHandler.handle(job);
        } catch (Exception e) {
            log.warn("a handler failed on a copy of a job: jobType={}, jobKey={}", job.type(), job.key(), e);
        }
    }
}
