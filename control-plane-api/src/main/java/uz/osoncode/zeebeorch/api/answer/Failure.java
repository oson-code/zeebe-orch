package uz.osoncode.zeebeorch.api.answer;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.Map;

/**
 * The job failed for a technical reason.
 *
 * @param retries        retries left, or null to use up one. With 0 an incident is raised.
 * @param retryBackoffMs how long Zeebe waits before offering the job again, or null.
 * @param errorMessage   shown in Operate.
 * @param variables      variables to write, or null.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Failure(@PositiveOrZero Integer retries, @PositiveOrZero Long retryBackoffMs, String errorMessage, Map<String, Object> variables) {
}
