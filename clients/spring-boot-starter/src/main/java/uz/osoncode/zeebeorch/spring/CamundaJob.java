package uz.osoncode.zeebeorch.spring;

import io.camunda.client.api.command.ClientException;
import io.camunda.client.api.response.ActivatedJob;
import io.camunda.client.api.response.DocumentReferenceResponse;
import io.camunda.client.api.response.UserTaskProperties;
import io.camunda.client.api.search.enums.JobKind;
import io.camunda.client.api.search.enums.ListenerEventType;
import java.text.MessageFormat;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import uz.osoncode.zeebeorch.client.Job;

/** A job in the form that Camunda's own workers get. */
final class CamundaJob implements ActivatedJob {

    /** The name under which the orchestrator takes jobs from Zeebe. */
    private static final String WORKER = "zeebe-orch";

    private final Job job;
    private final Values values;

    CamundaJob(Job job, Values values) {
        this.job = job;
        this.values = values;
    }

    static UserTaskProperties userTask(Job job, Values values) {
        return job.details().userTask() == null ? null : JsonView.of(UserTaskProperties.class, job.details().userTask(), values);
    }

    @Override
    public long getKey() {
        return job.key();
    }

    @Override
    public String getType() {
        return job.type();
    }

    @Override
    public long getProcessInstanceKey() {
        return job.details().processInstanceKey();
    }

    @Override
    public String getBpmnProcessId() {
        return job.details().bpmnProcessId();
    }

    @Override
    public int getProcessDefinitionVersion() {
        return job.details().processDefinitionVersion();
    }

    @Override
    public long getProcessDefinitionKey() {
        return job.details().processDefinitionKey();
    }

    @Override
    public String getElementId() {
        return job.details().elementId();
    }

    @Override
    public long getElementInstanceKey() {
        return job.details().elementInstanceKey();
    }

    @Override
    public Map<String, String> getCustomHeaders() {
        return job.headers();
    }

    @Override
    public String getWorker() {
        return WORKER;
    }

    @Override
    public int getRetries() {
        return job.details().retries();
    }

    @Override
    public int getPriority() {
        return job.details().priority();
    }

    /** The orchestrator keeps extending the lock in Zeebe, so this is no limit for the work. */
    @Override
    public long getDeadline() {
        return job.envelope().deadline().toEpochMilli();
    }

    @Override
    public String getVariables() {
        return values.write(job.variables());
    }

    @Override
    public Map<String, Object> getVariablesAsMap() {
        return job.variables();
    }

    @Override
    public <T> T getVariablesAsType(Class<T> type) {
        return type.cast(values.read("the variables", job.variables(), type));
    }

    @Override
    public Object getVariable(String name) {
        if (!job.variables().containsKey(name)) {
            throw new ClientException(MessageFormat.format("The variable {0} is not available", name));
        }
        return job.variables().get(name);
    }

    @Override
    public UserTaskProperties getUserTask() {
        return userTask(job, values);
    }

    @Override
    public JobKind getKind() {
        return JobKind.valueOf(job.details().kind().name());
    }

    @Override
    public ListenerEventType getListenerEventType() {
        return job.details().listenerEvent() == null ? ListenerEventType.UNSPECIFIED : ListenerEventType.valueOf(job.details().listenerEvent());
    }

    @Override
    public String toJson() {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("key", getKey());
        fields.put("type", getType());
        fields.put("customHeaders", getCustomHeaders());
        fields.put("processInstanceKey", getProcessInstanceKey());
        fields.put("bpmnProcessId", getBpmnProcessId());
        fields.put("processDefinitionVersion", getProcessDefinitionVersion());
        fields.put("processDefinitionKey", getProcessDefinitionKey());
        fields.put("elementId", getElementId());
        fields.put("elementInstanceKey", getElementInstanceKey());
        fields.put("worker", getWorker());
        fields.put("retries", getRetries());
        fields.put("priority", getPriority());
        fields.put("deadline", getDeadline());
        fields.put("variables", getVariables());
        fields.put("tenantId", getTenantId());
        return values.write(fields);
    }

    @Override
    public String getTenantId() {
        return job.envelope().tenantId();
    }

    @Override
    public String getPhysicalTenantId() {
        return job.details().physicalTenantId();
    }

    @Override
    public List<DocumentReferenceResponse> getDocumentReferences(String name) {
        return documents(getVariable(name)).stream().map(reference -> JsonView.of(DocumentReferenceResponse.class, values.properties(reference), values)).toList();
    }

    /** One document may come without a list around it. */
    private static Collection<?> documents(Object variable) {
        if (variable == null) {
            return List.of();
        }
        return variable instanceof Collection<?> several ? several : List.of(variable);
    }

    @Override
    public Set<String> getTags() {
        return new LinkedHashSet<>(job.details().tags());
    }

    @Override
    public Long getRootProcessInstanceKey() {
        return job.details().rootProcessInstanceKey();
    }

    @Override
    public String getBusinessId() {
        return job.details().businessId();
    }

    /** @return always null: only the orchestrator holds the lease in Zeebe, and nobody else can settle the job there. */
    @Override
    public String getJobLeaseToken() {
        return null;
    }

    /** Without the variables, because this ends up in logs. */
    @Override
    public String toString() {
        return MessageFormat.format("CamundaJob[type={0}, key={1}]", getType(), String.valueOf(getKey()));
    }
}
