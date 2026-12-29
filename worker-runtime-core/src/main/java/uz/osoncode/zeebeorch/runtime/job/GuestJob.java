package uz.osoncode.zeebeorch.runtime.job;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Map;
import uz.osoncode.zeebeorch.client.Job;
import uz.osoncode.zeebeorch.transport.envelope.JobDetails;
import uz.osoncode.zeebeorch.transport.envelope.JobEnvelope;

/** The job as the code of a worker sees it. Keys are texts, because JavaScript cannot hold such large numbers exactly. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record GuestJob(String key, String type, String environment, String tenantId, int attempt, String idempotencyKey, Instant deadline, Map<String, String> headers, Map<String, Object> variables, JobDetails details) {

    static GuestJob of(Job job) {
        JobEnvelope envelope = job.envelope();
        return new GuestJob(String.valueOf(envelope.jobKey()), envelope.jobType(), envelope.environment(), envelope.tenantId(), envelope.attempt(), envelope.idempotencyKey(), envelope.deadline(), envelope.headers(), envelope.variables(), envelope.job());
    }
}
