package uz.osoncode.zeebeorch.transport.envelope;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * The message every worker receives, whatever the broker.
 *
 * @param specVersion    the envelope version, {@value #SPEC_VERSION}.
 * @param mode           real work or a shadow copy.
 * @param dispatchId     this run of the job. Every lease call names it.
 * @param leaseToken     proves the caller received this message; null for shadow copies.
 * @param fencingEpoch   rises with every run of the job, so answers of older runs are refused.
 * @param attempt        1 for the first run of the job.
 * @param idempotencyKey the same for every run of the job. Pass it to payment providers and other outside systems.
 * @param environment    the Camunda environment.
 * @param tenantId       the Camunda tenant.
 * @param jobType        the BPMN job type.
 * @param jobKey         the Zeebe job key, as a JSON string.
 * @param deadline       the claim deadline, repeated here for quick access.
 * @param lease          the time limits.
 * @param job            what Zeebe says about the job.
 * @param traceparent    W3C trace context to continue, or null.
 * @param tracestate     W3C trace state, or null.
 * @param headers        BPMN custom headers.
 * @param variables      process variables.
 */
public record JobEnvelope(
        String specVersion,
        DeliveryMode mode,
        UUID dispatchId,
        String leaseToken,
        long fencingEpoch,
        int attempt,
        String idempotencyKey,
        String environment,
        String tenantId,
        String jobType,
        @JsonFormat(shape = JsonFormat.Shape.STRING) long jobKey,
        Instant deadline,
        LeaseTerms lease,
        JobDetails job,
        String traceparent,
        String tracestate,
        Map<String, String> headers,
        Map<String, Object> variables) {

    /** The version this build writes. */
    public static final String SPEC_VERSION = "1";

    /**
     * @throws IllegalArgumentException when an active message has no lease token, or a shadow copy has one.
     */
    public JobEnvelope {
        if ((mode == DeliveryMode.ACTIVE) != (leaseToken != null)) {
            throw new IllegalArgumentException("an active message needs a lease token and a shadow copy must not have one");
        }
        headers = headers == null ? Map.of() : Map.copyOf(headers);
        // process variables may be null, which Map.copyOf refuses
        variables = variables == null ? Map.of() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(variables));
    }

    /** Leaves out the token and the variables, so an envelope can be logged safely. */
    @Override
    public String toString() {
        return java.text.MessageFormat.format("JobEnvelope[dispatchId={0}, jobType={1}, jobKey={2}, epoch={3}, attempt={4}, mode={5}]",
                dispatchId, jobType, String.valueOf(jobKey), String.valueOf(fencingEpoch), attempt, mode);
    }
}
