package uz.osoncode.zeebeorch.transport.envelope;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.util.List;
import java.util.Map;

/**
 * Everything Zeebe says about the job beyond its routing data. Keys are JSON strings: they are 64-bit numbers, and
 * JavaScript loses digits above 2^53.
 *
 * @param kind                     what produced the job.
 * @param listenerEvent            the listener event, such as {@code COMPLETING}; empty for ordinary jobs.
 * @param processInstanceKey       the process instance.
 * @param rootProcessInstanceKey   the top-level instance; null when the job came over gRPC, which does not carry it.
 * @param bpmnProcessId            the BPMN process id.
 * @param processDefinitionKey     the deployed definition.
 * @param processDefinitionVersion the definition version.
 * @param elementId                the BPMN element id.
 * @param elementInstanceKey       the element instance.
 * @param retries                  Zeebe retries left.
 * @param priority                 Zeebe job priority; higher runs first.
 * @param tags                     process instance tags.
 * @param businessId               the business id, or null.
 * @param physicalTenantId         the physical tenant, or null.
 * @param userTask                 user task data for task listeners, or null.
 * @param documents                references to documents held in Camunda's document store.
 */
public record JobDetails(
        JobKind kind,
        String listenerEvent,
        @JsonFormat(shape = JsonFormat.Shape.STRING) long processInstanceKey,
        @JsonFormat(shape = JsonFormat.Shape.STRING) Long rootProcessInstanceKey,
        String bpmnProcessId,
        @JsonFormat(shape = JsonFormat.Shape.STRING) long processDefinitionKey,
        int processDefinitionVersion,
        String elementId,
        @JsonFormat(shape = JsonFormat.Shape.STRING) long elementInstanceKey,
        int retries,
        int priority,
        List<String> tags,
        String businessId,
        String physicalTenantId,
        Map<String, Object> userTask,
        List<Map<String, Object>> documents) {

    public JobDetails {
        tags = tags == null ? List.of() : List.copyOf(tags);
        documents = documents == null ? List.of() : List.copyOf(documents);
    }
}
