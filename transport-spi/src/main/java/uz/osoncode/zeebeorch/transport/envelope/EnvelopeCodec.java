package uz.osoncode.zeebeorch.transport.envelope;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.transport.adapter.OutboundMessage;
import uz.osoncode.zeebeorch.transport.exception.EnvelopeFormatException;

/** Turns envelopes into broker messages and back. Thread-safe. */
public final class EnvelopeCodec {

    /** Native broker header holding the dispatch id. */
    public static final String HEADER_DISPATCH_ID = "zo-dispatch-id";
    /** Native broker header holding the job type. */
    public static final String HEADER_JOB_TYPE = "zo-job-type";
    /** Native broker header holding the delivery mode. */
    public static final String HEADER_MODE = "zo-mode";
    /** W3C trace context header. */
    public static final String HEADER_TRACEPARENT = "traceparent";
    /** W3C trace state header. */
    public static final String HEADER_TRACESTATE = "tracestate";

    private final JsonMapper json = JsonMapper.builder()
            // newer orchestrators may add fields
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    /**
     * @param envelope the envelope to send.
     * @return the message, with trace context and ids repeated as broker headers.
     */
    public OutboundMessage encode(JobEnvelope envelope) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(HEADER_DISPATCH_ID, envelope.dispatchId().toString());
        headers.put(HEADER_JOB_TYPE, envelope.jobType());
        headers.put(HEADER_MODE, envelope.mode().name());
        putIfPresent(headers, HEADER_TRACEPARENT, envelope.traceparent());
        putIfPresent(headers, HEADER_TRACESTATE, envelope.tracestate());
        return new OutboundMessage(envelope.dispatchId().toString(), json.writeValueAsBytes(envelope), headers, envelope.job().priority());
    }

    /**
     * @param body the message body.
     * @return the envelope.
     * @throws EnvelopeFormatException when the body is not a valid envelope.
     */
    public JobEnvelope decode(byte[] body) {
        try {
            return json.readValue(body, JobEnvelope.class);
        } catch (JacksonException e) {
            throw new EnvelopeFormatException("message body is not a job envelope", e);
        }
    }

    /** @return the envelope as JSON text, for the outbox. */
    public String toJson(JobEnvelope envelope) {
        return new String(json.writeValueAsBytes(envelope), StandardCharsets.UTF_8);
    }

    private static void putIfPresent(Map<String, String> headers, String name, String value) {
        if (value != null) {
            headers.put(name, value);
        }
    }
}
