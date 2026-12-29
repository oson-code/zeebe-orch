package uz.osoncode.zeebeorch.zeebe.job;

import io.camunda.client.api.response.ActivatedJob;
import io.camunda.client.api.response.UserTaskProperties;
import io.camunda.client.api.search.enums.ListenerEventType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import uz.osoncode.zeebeorch.ledger.model.JobRef;
import uz.osoncode.zeebeorch.ledger.model.OfferedJob;
import uz.osoncode.zeebeorch.transport.envelope.JobDetails;
import uz.osoncode.zeebeorch.transport.envelope.JobKind;

/** Turns Zeebe jobs into ledger jobs. */
final class JobTranslator {

    /** Marks a variable that refers to a document in Camunda's store. */
    private static final String DOCUMENT_MARKER = "camunda.document.type";

    private JobTranslator() {
    }

    static OfferedJob translate(String environment, ActivatedJob job) {
        Map<String, Object> variables = job.getVariablesAsMap();
        JobDetails details = new JobDetails(JobKind.valueOf(job.getKind().name()), listenerEvent(job.getListenerEventType()), job.getProcessInstanceKey(),
                job.getRootProcessInstanceKey(), job.getBpmnProcessId(), job.getProcessDefinitionKey(), job.getProcessDefinitionVersion(), job.getElementId(),
                job.getElementInstanceKey(), job.getRetries(), job.getPriority(), job.getTags() == null ? List.of() : List.copyOf(job.getTags()), emptyToNull(job.getBusinessId()),
                emptyToNull(job.getPhysicalTenantId()), userTask(job.getUserTask()), documents(variables));
        return new OfferedJob(new JobRef(environment, job.getKey()), job.getTenantId(), job.getType(), emptyToNull(job.getJobLeaseToken()), Instant.ofEpochMilli(job.getDeadline()),
                details, job.getCustomHeaders(), variables);
    }

    private static String listenerEvent(ListenerEventType event) {
        return event == null || event == ListenerEventType.UNSPECIFIED ? null : event.name();
    }

    private static Map<String, Object> userTask(UserTaskProperties task) {
        if (task == null || task.getUserTaskKey() == null) {
            return null;
        }
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("userTaskKey", String.valueOf(task.getUserTaskKey()));
        fields.put("action", task.getAction());
        fields.put("assignee", task.getAssignee());
        fields.put("candidateGroups", task.getCandidateGroups());
        fields.put("candidateUsers", task.getCandidateUsers());
        fields.put("changedAttributes", task.getChangedAttributes());
        fields.put("dueDate", task.getDueDate() == null ? null : task.getDueDate().toString());
        fields.put("followUpDate", task.getFollowUpDate() == null ? null : task.getFollowUpDate().toString());
        fields.put("formKey", task.getFormKey() == null ? null : String.valueOf(task.getFormKey()));
        fields.put("priority", task.getPriority());
        return fields;
    }

    private static List<Map<String, Object>> documents(Map<String, Object> variables) {
        List<Map<String, Object>> found = new ArrayList<>();
        variables.values().forEach(value -> collectDocuments(value, found));
        return found;
    }

    @SuppressWarnings("unchecked")
    private static void collectDocuments(Object value, List<Map<String, Object>> found) {
        if (value instanceof Map<?, ?> map) {
            if (map.containsKey(DOCUMENT_MARKER)) {
                found.add((Map<String, Object>) map);
                return;
            }
            map.values().forEach(nested -> collectDocuments(nested, found));
        }
        if (value instanceof List<?> list) {
            list.forEach(nested -> collectDocuments(nested, found));
        }
    }

    private static String emptyToNull(String text) {
        return text == null || text.isEmpty() ? null : text;
    }
}
