package uz.osoncode.zeebeorch.api.worker;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;

/**
 * Registers a worker, or registers it again after a restart.
 *
 * @param workerId     unique and stable per running instance.
 * @param environment  the Camunda environment.
 * @param tenantId     the Camunda tenant; {@code <default>} when tenants are not used.
 * @param jobTypes     the job types it serves.
 * @param channel      where it consumes. Null to be assigned one.
 * @param capabilities what it supports, such as {@code gpu}.
 * @param canary       whether to run beside an existing version, starting with no traffic; null for no.
 * @param ownerEpoch   the last known ownership number, to take over an id registered with another token; else null.
 * @param metadata     free text shown in the UI, such as version and host.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RegisterRequest(
        @NotBlank @Size(max = 128) @Pattern(regexp = "[A-Za-z0-9._:-]+") String workerId,
        @NotBlank String environment,
        @NotBlank String tenantId,
        @NotEmpty List<@Valid @NotNull JobTypeBinding> jobTypes,
        @Valid ChannelRequest channel,
        List<String> capabilities,
        Boolean canary,
        Long ownerEpoch,
        Map<String, String> metadata) {

    public RegisterRequest {
        canary = Boolean.TRUE.equals(canary);
    }

    /**
     * A job type to serve.
     *
     * @param jobType        the BPMN job type.
     * @param headerMatchers serve only jobs whose BPMN headers have exactly these values; null for all.
     */
    public record JobTypeBinding(@NotBlank @Size(max = 255) String jobType, Map<String, String> headerMatchers) {
    }

    /**
     * Where the worker wants to consume.
     *
     * @param transport     {@code redis}, {@code kafka}, {@code rabbitmq}, {@code activemq} or a custom one.
     * @param destination   topic, stream or queue; null to be assigned one per job type.
     * @param consumerGroup consumer group; null for one with the name of the destination. On Kafka, job types that share a
     *                      group also share its interruptions, whenever one of their workers comes or goes.
     */
    public record ChannelRequest(@NotBlank String transport, @Size(max = 200) @Pattern(regexp = "[A-Za-z0-9._:-]+") String destination,
                                 @Size(max = 200) @Pattern(regexp = "[A-Za-z0-9._:-]+") String consumerGroup) {
    }
}
