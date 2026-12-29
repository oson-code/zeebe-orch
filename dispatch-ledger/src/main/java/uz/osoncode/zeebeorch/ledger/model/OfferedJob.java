package uz.osoncode.zeebeorch.ledger.model;

import java.time.Instant;
import uz.osoncode.zeebeorch.transport.envelope.JobDetails;
import java.util.Map;

/**
 * A job Zeebe handed to the orchestrator.
 *
 * @param ref              the job.
 * @param tenantId         the tenant.
 * @param jobType          the job type.
 * @param nativeLeaseToken Zeebe's lease token, or null when leases are off.
 * @param zeebeDeadline    when Zeebe's lock ends.
 * @param details          what Zeebe says about the job.
 * @param headers          BPMN custom headers.
 * @param variables        process variables.
 */
public record OfferedJob(JobRef ref, String tenantId, String jobType, String nativeLeaseToken, Instant zeebeDeadline, JobDetails details,
                         Map<String, String> headers, Map<String, Object> variables) {
}
