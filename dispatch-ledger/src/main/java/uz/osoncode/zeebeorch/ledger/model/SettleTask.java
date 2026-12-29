package uz.osoncode.zeebeorch.ledger.model;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import uz.osoncode.zeebeorch.ledger.enums.SettleKind;

/**
 * A command to send to Zeebe now.
 *
 * @param id               the command.
 * @param dispatchId       the run.
 * @param job              the job.
 * @param tenantId         the tenant.
 * @param jobType          the job type.
 * @param age              how long ago the run began.
 * @param kind             the command kind.
 * @param payload          its arguments.
 * @param nativeLeaseToken Zeebe's current lease token, or null.
 * @param retries          Zeebe retries left when the job was offered.
 * @param attempts         attempts so far, this one included.
 * @param traceparent      trace context, or null.
 */
public record SettleTask(UUID id, UUID dispatchId, JobRef job, String tenantId, String jobType, Duration age, SettleKind kind, Map<String, Object> payload, String nativeLeaseToken,
                         int retries, int attempts, String traceparent) {
}
