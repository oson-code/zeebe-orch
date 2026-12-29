package uz.osoncode.zeebeorch.zeebe.job;

/**
 * What one poller asks for.
 *
 * @param environment the Camunda environment.
 * @param tenantId    the tenant.
 * @param jobType     the job type.
 */
public record PollKey(String environment, String tenantId, String jobType) {
}
