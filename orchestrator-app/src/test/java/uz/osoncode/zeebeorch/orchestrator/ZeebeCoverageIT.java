package uz.osoncode.zeebeorch.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.camunda.client.CamundaClient;
import io.camunda.client.api.command.AgentInstanceHistoryContent;
import io.camunda.client.api.command.AgentInstanceHistoryItem;
import io.camunda.client.api.command.FinalCommandStep;
import io.camunda.client.api.command.ProblemException;
import io.camunda.client.api.response.Decision;
import io.camunda.client.api.response.DocumentReferenceBatchResponse;
import io.camunda.client.api.response.DocumentReferenceResponse;
import io.camunda.client.api.search.enums.AgentInstanceHistoryRole;
import io.camunda.client.api.search.enums.GlobalTaskListenerEventType;
import io.camunda.client.api.search.enums.OwnerType;
import io.camunda.client.api.search.enums.PermissionType;
import io.camunda.client.api.search.enums.ProcessInstanceState;
import io.camunda.client.api.search.enums.ResourceType;
import io.camunda.client.api.search.enums.UserTaskState;
import io.camunda.client.api.search.response.DecisionInstance;
import io.camunda.client.api.search.response.Form;
import io.camunda.client.api.search.response.Incident;
import io.camunda.client.api.search.response.Job;
import io.camunda.client.api.search.response.SearchResponse;
import io.camunda.client.api.search.response.UserTask;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.awaitility.core.ThrowingRunnable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import uz.osoncode.zeebeorch.orchestrator.support.CoverageList;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.orchestrator.support.RecordingClient;
import uz.osoncode.zeebeorch.zeebe.support.Bpmn;

/**
 * Camunda's own client works through the orchestrator. Commands and queries run with real data; whatever is left is at least
 * sent, and Camunda itself must answer. The last test compares the result with docs/zeebe-coverage.md.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ZeebeCoverageIT {

    private static final String REAL = "real data";
    private static final String ANSWERED = "answered by Camunda";
    private static final Duration SOON = Duration.ofSeconds(30);

    private static RecordingClient recording;
    private static CamundaClient camunda;

    private final String id = MessageFormat.format("c{0}", UUID.randomUUID().toString().replace("-", "").substring(0, 12));

    @BeforeAll
    static void connect() {
        Orchestrator.startWith(Map.of("services.camunda.environments.default.gateway-areas", "SECRETS,CLOCK,RECOVERY,IDENTITY", "services.camunda.environments.default.request-timeout", "2s"));
        Map<String, Object> token = Map.of("name", "coverage", "grants", List.of(Map.of("role", "ADMIN")));
        String secret = Orchestrator.admin().post("/v1/tokens", token).body().get("token").asString();
        recording = new RecordingClient(URI.create(MessageFormat.format("{0}/v1/environments/default/camunda", Orchestrator.url())), secret);
        camunda = recording.recorded();
    }

    @AfterAll
    static void disconnect() {
        recording.close();
        Orchestrator.startWith(Map.of());
    }

    @Test
    void shouldRunProcesses() {
        long definition = deploy(Bpmn.serviceTask(id, id, ""));
        long target = deploy(Bpmn.serviceTask(MessageFormat.format("{0}b", id), id, ""));
        long instance = start();
        soon(() -> camunda.newProcessInstanceGetRequest(instance).send().join());

        camunda.newSetVariablesCommand(instance).variables(Map.of("n", 1)).send().join();
        camunda.newAssignProcessInstanceBusinessIdCommand(instance).businessId(id).send().join();
        camunda.newSuspendProcessInstanceCommand(instance).send().join();
        camunda.newResumeProcessInstanceCommand(instance).send().join();
        camunda.newMigrateProcessInstanceCommand(instance).migrationPlan(target).addMappingInstruction("task", "task").send().join();
        camunda.newModifyProcessInstanceCommand(instance).activateElement("task").send().join();
        assertThat(found(() -> camunda.newVariableSearchRequest().filter(filter -> filter.processInstanceKey(instance)).send().join())).hasSize(1);
        long variable = camunda.newVariableSearchRequest().filter(filter -> filter.processInstanceKey(instance)).send().join().items().getFirst().getVariableKey();
        assertThat(camunda.newVariableGetRequest(variable).send().join().getValue()).isEqualTo("1");
        assertThat(found(() -> camunda.newElementInstanceSearchRequest().filter(filter -> filter.processInstanceKey(instance).elementId("task")).send().join())).isNotEmpty();
        long element = camunda.newElementInstanceSearchRequest().filter(filter -> filter.processInstanceKey(instance).elementId("task")).send().join().items().getFirst().getElementInstanceKey();
        assertThat(camunda.newElementInstanceGetRequest(element).send().join().getElementId()).isEqualTo("task");
        assertThat(camunda.newProcessInstanceElementStatisticsRequest(instance).send().join()).isNotEmpty();
        camunda.newProcessInstanceSequenceFlowsRequest(instance).send().join();
        camunda.newProcessInstanceGetCallHierarchyRequest(instance).send().join();
        assertThat(camunda.newProcessDefinitionElementStatisticsRequest(definition).send().join()).isNotNull();
        camunda.newCancelInstanceCommand(instance).send().join();
        assertThat(found(() -> camunda.newProcessInstanceSearchRequest().filter(filter -> filter.processInstanceKey(instance).state(ProcessInstanceState.TERMINATED)).send().join())).hasSize(1);
        camunda.newDeleteProcessInstanceCommand(instance).send().join();
    }

    /** The process takes longer than the orchestrator gives its own commands. */
    @Test
    void shouldWaitForTheResult_whenACallerStartsAProcess() {
        deploy(Bpmn.process(id, """
                <bpmn:startEvent id="start"/><bpmn:sequenceFlow id="f1" sourceRef="start" targetRef="pause"/>
                <bpmn:intermediateCatchEvent id="pause"><bpmn:timerEventDefinition id="td"><bpmn:timeDuration>PT3S</bpmn:timeDuration></bpmn:timerEventDefinition></bpmn:intermediateCatchEvent>
                <bpmn:sequenceFlow id="f2" sourceRef="pause" targetRef="end"/><bpmn:endEvent id="end"/>
                """));

        assertThat(camunda.newCreateInstanceCommand().bpmnProcessId(id).latestVersion().variables(Map.of("n", 7)).withResult().requestTimeout(Duration.ofSeconds(20)).send().join().getVariablesAsMap()).containsEntry("n", 7);
    }

    @Test
    void shouldDescribeDefinitions() {
        long definition = deploy(Bpmn.serviceTask(id, id, ""));
        start();
        soon(() -> camunda.newProcessDefinitionGetRequest(definition).send().join());

        assertThat(camunda.newProcessDefinitionSearchRequest().filter(filter -> filter.processDefinitionId(id)).send().join().items()).hasSize(1);
        assertThat(camunda.newProcessDefinitionGetXmlRequest(definition).send().join()).contains("serviceTask");
        camunda.newProcessDefinitionInstanceStatisticsRequest().send().join();
        camunda.newProcessDefinitionInstanceVersionStatisticsRequest(id).send().join();
        camunda.newProcessDefinitionMessageSubscriptionStatisticsRequest().send().join();
        camunda.newResourceSearchRequest().send().join();
        assertThat(camunda.newTopologyRequest().send().join().getClusterSize()).isEqualTo(1);
        camunda.newStatusRequest().send().join();
        camunda.newDeleteResourceCommand(definition).send().join();
    }

    @Test
    void shouldDeliverMessagesAndSignals() {
        deploy(Bpmn.process(id, """
                <bpmn:startEvent id="start"/><bpmn:sequenceFlow id="f1" sourceRef="start" targetRef="first"/>
                <bpmn:receiveTask id="first" messageRef="m1"/><bpmn:sequenceFlow id="f2" sourceRef="first" targetRef="second"/>
                <bpmn:receiveTask id="second" messageRef="m1"/><bpmn:sequenceFlow id="f3" sourceRef="second" targetRef="third"/>
                <bpmn:intermediateCatchEvent id="third"><bpmn:signalEventDefinition id="sd" signalRef="s1"/></bpmn:intermediateCatchEvent>
                <bpmn:sequenceFlow id="f4" sourceRef="third" targetRef="end"/><bpmn:endEvent id="end"/>
                """).replace("<bpmn:process ", """
                <bpmn:message id="m1" name="NAME"><bpmn:extensionElements><zeebe:subscription correlationKey="=key"/></bpmn:extensionElements></bpmn:message>
                <bpmn:signal id="s1" name="NAME"/><bpmn:process\s""".replace("NAME", id)));
        long instance = camunda.newCreateInstanceCommand().bpmnProcessId(id).latestVersion().variables(Map.of("key", id)).send().join().getProcessInstanceKey();

        camunda.newPublishMessageCommand().messageName(id).correlationKey(id).timeToLive(Duration.ofMinutes(1)).send().join();
        assertThat(found(() -> camunda.newCorrelatedMessageSubscriptionSearchRequest().filter(filter -> filter.processInstanceKey(instance)).send().join())).hasSize(1);
        assertThat(found(() -> camunda.newMessageSubscriptionSearchRequest().filter(filter -> filter.processInstanceKey(instance).elementId("second")).send().join())).isNotEmpty();
        assertThat(camunda.newCorrelateMessageCommand().messageName(id).correlationKey(id).send().join().getProcessInstanceKey()).isEqualTo(instance);
        soon(() -> assertThat(camunda.newElementInstanceSearchRequest().filter(filter -> filter.processInstanceKey(instance).elementId("third")).send().join().items()).hasSize(1));
        camunda.newBroadcastSignalCommand().signalName(id).send().join();
        assertThat(found(() -> camunda.newProcessInstanceSearchRequest().filter(filter -> filter.processInstanceKey(instance).state(ProcessInstanceState.COMPLETED)).send().join())).hasSize(1);
    }

    @Test
    void shouldEvaluateDecisionsAndExpressions() {
        String model = """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="https://www.omg.org/spec/DMN/20191111/MODEL/" id="drg_ID" name="drg" namespace="http://test">
                  <decision id="ID" name="Rate"><variable id="v" name="rate"/><literalExpression id="l"><text>amount * 2</text></literalExpression></decision>
                </definitions>
                """.replace("ID", id);
        Decision decision = camunda.newDeployResourceCommand().addResourceStringUtf8(model, MessageFormat.format("{0}.dmn", id)).send().join().getDecisions().getFirst();

        assertThat(camunda.newEvaluateDecisionCommand().decisionId(id).variables(Map.of("amount", 21)).send().join().getDecisionOutput()).isEqualTo("42");
        assertThat(camunda.newEvaluateExpressionCommand().expression("=1 + 2").send().join().getResult()).isEqualTo(3);
        camunda.newEvaluateConditionalCommand().variables(Map.of("nothing", "waits for this")).send().join();
        DecisionInstance run = found(() -> camunda.newDecisionInstanceSearchRequest().filter(filter -> filter.decisionDefinitionId(id)).send().join()).getFirst();
        assertThat(camunda.newDecisionInstanceGetRequest(run.getDecisionInstanceId()).send().join().getResult()).isEqualTo("42");
        assertThat(found(() -> camunda.newDecisionDefinitionSearchRequest().filter(filter -> filter.decisionDefinitionId(id)).send().join())).hasSize(1);
        assertThat(camunda.newDecisionDefinitionGetRequest(decision.getDecisionKey()).send().join().getDmnDecisionId()).isEqualTo(id);
        assertThat(camunda.newDecisionDefinitionGetXmlRequest(decision.getDecisionKey()).send().join()).contains(id);
        camunda.newDecisionRequirementsSearchRequest().send().join();
        camunda.newDecisionRequirementsGetRequest(decision.getDecisionRequirementsKey()).send().join();
        assertThat(camunda.newDecisionRequirementsGetXmlRequest(decision.getDecisionRequirementsKey()).send().join()).contains(id);
        camunda.newDeleteDecisionInstanceCommand(run.getDecisionInstanceKey()).send().join();
    }

    @Test
    void shouldHandleUserTasks() {
        camunda.newDeployResourceCommand().addResourceStringUtf8(Bpmn.process(id, """
                <bpmn:startEvent id="start"/><bpmn:sequenceFlow id="f1" sourceRef="start" targetRef="review"/>
                <bpmn:userTask id="review"><bpmn:extensionElements><zeebe:userTask/><zeebe:formDefinition formId="ID"/></bpmn:extensionElements></bpmn:userTask>
                <bpmn:sequenceFlow id="f2" sourceRef="review" targetRef="end"/><bpmn:endEvent id="end"/>
                """.replace("ID", id)), MessageFormat.format("{0}.bpmn", id))
                .addResourceStringUtf8("""
                {"id":"ID","type":"default","schemaVersion":16,"executionPlatform":"Camunda Cloud","executionPlatformVersion":"8.10.0","components":[]}
                """.replace("ID", id), MessageFormat.format("{0}.form", id)).send().join();
        long instance = camunda.newCreateInstanceCommand().bpmnProcessId(id).latestVersion().variables(Map.of("n", 1)).send().join().getProcessInstanceKey();
        UserTask task = found(() -> camunda.newUserTaskSearchRequest().filter(filter -> filter.processInstanceKey(instance).state(UserTaskState.CREATED)).send().join()).getFirst();
        long key = task.getUserTaskKey();

        camunda.newAssignUserTaskCommand(key).assignee("ann").send().join();
        soon(() -> assertThat(camunda.newUserTaskGetRequest(key).send().join().getAssignee()).isEqualTo("ann"));
        camunda.newUnassignUserTaskCommand(key).send().join();
        camunda.newUpdateUserTaskCommand(key).candidateGroups("sales").priority(70).send().join();
        Form form = camunda.newUserTaskGetFormRequest(key).send().join();
        assertThat(form.getFormId()).isEqualTo(id);
        assertThat(camunda.newFormGetRequest(form.getFormKey()).send().join().getFormId()).isEqualTo(id);
        camunda.newUserTaskVariableSearchRequest(key).send().join();
        camunda.newUserTaskEffectiveVariableSearchRequest(key).send().join();
        camunda.newUserTaskAuditLogSearchRequest(key).send().join();
        camunda.newCompleteUserTaskCommand(key).variables(Map.of("approved", true)).send().join();
        assertThat(found(() -> camunda.newProcessInstanceSearchRequest().filter(filter -> filter.processInstanceKey(instance).state(ProcessInstanceState.COMPLETED)).send().join())).hasSize(1);
    }

    @Test
    void shouldResolveIncidents_andChangeJobs() {
        deploy(Bpmn.serviceTask(id, "=wanted", ""));
        long instance = start();
        Incident incident = found(() -> camunda.newIncidentSearchRequest().filter(filter -> filter.processInstanceKey(instance)).send().join()).getFirst();
        assertThat(camunda.newIncidentGetRequest(incident.getIncidentKey()).send().join().getElementId()).isEqualTo("task");
        assertThat(camunda.newIncidentsByProcessInstanceSearchRequest(instance).send().join().items()).hasSize(1);
        camunda.newIncidentsByElementInstanceSearchRequest(incident.getElementInstanceKey()).send().join();
        camunda.newIncidentProcessInstanceStatisticsByErrorRequest().send().join();

        camunda.newSetVariablesCommand(instance).variables(Map.of("wanted", id)).send().join();
        camunda.newResolveIncidentCommand(incident.getIncidentKey()).send().join();
        Job job = found(() -> camunda.newJobSearchRequest().filter(filter -> filter.processInstanceKey(instance)).send().join()).getFirst();
        camunda.newUpdateRetriesCommand(job.getJobKey()).retries(5).send().join();
        camunda.newUpdateJobPriorityCommand(job.getJobKey()).priority(9).send().join();
        camunda.newUpdateJobCommand(job.getJobKey()).updateRetries(6).send().join();
        soon(() -> assertThat(camunda.newJobSearchRequest().filter(filter -> filter.processInstanceKey(instance)).send().join().items().getFirst().getRetries()).isEqualTo(6));
        camunda.newResolveProcessInstanceIncidentsCommand(instance).send().join();

        OffsetDateTime from = OffsetDateTime.now().minusHours(1);
        OffsetDateTime to = OffsetDateTime.now().plusHours(1);
        camunda.newGlobalJobStatisticsRequest(from, to).send().join();
        camunda.newJobTypeStatisticsRequest(from, to).send().join();
        camunda.newJobWorkerStatisticsRequest(from, to, id).send().join();
        camunda.newJobTimeSeriesStatisticsRequest(from, to, id).send().join();
        camunda.newJobErrorStatisticsRequest(from, to, id).send().join();
        camunda.newUsageMetricsRequest(from, to).send().join();
    }

    @Test
    void shouldRunBatchOperations() {
        deploy(Bpmn.serviceTask(id, id, ""));
        long instance = start();
        soon(() -> camunda.newProcessInstanceGetRequest(instance).send().join());

        String batch = camunda.newCreateBatchOperationCommand().processInstanceCancel().filter(filter -> filter.processDefinitionId(id)).send().join().getBatchOperationKey();

        soon(() -> assertThat(camunda.newBatchOperationGetRequest(batch).send().join().getOperationsCompletedCount()).isEqualTo(1));
        assertThat(found(() -> camunda.newBatchOperationItemsSearchRequest().filter(filter -> filter.batchOperationKey(batch)).send().join())).hasSize(1);
        assertThat(camunda.newBatchOperationSearchRequest().send().join().items()).isNotEmpty();
    }

    @Test
    void shouldStoreDocumentsUnchanged() throws IOException {
        byte[] content = "G\u00f6teborg \u2713".getBytes(StandardCharsets.UTF_8);

        DocumentReferenceResponse document = camunda.newCreateDocumentCommand().content(content).fileName("a.txt").contentType("text/plain").send().join();
        DocumentReferenceBatchResponse batch = camunda.newCreateDocumentBatchCommand().addDocument().content("one").fileName("1.txt").done().addDocument().content("two").fileName("2.txt").done().send().join();

        try (InputStream stored = camunda.newDocumentContentGetRequest(document).send().join()) {
            assertThat(stored.readAllBytes()).isEqualTo(content);
        }
        assertThat(batch.getCreatedDocuments()).hasSize(2);
        camunda.newDeleteDocumentCommand(document).send().join();
    }

    @Test
    void shouldKeepClusterVariables() {
        camunda.newGloballyScopedClusterVariableCreateRequest().create(id, "a").send().join();
        soon(() -> assertThat(camunda.newGloballyScopedClusterVariableGetRequest().withName(id).send().join().getValue()).contains("a"));
        camunda.newGloballyScopedClusterVariableUpdateRequest().update(id, "b").send().join();
        assertThat(found(() -> camunda.newClusterVariableSearchRequest().filter(filter -> filter.name(id)).send().join())).hasSize(1);
        camunda.newGloballyScopedClusterVariableDeleteRequest().delete(id).send().join();
    }

    @Test
    void shouldManageGlobalListeners() {
        camunda.newCreateGlobalTaskListenerRequest().id(id).type(id).eventType(GlobalTaskListenerEventType.CREATING).send().join();
        soon(() -> assertThat(camunda.newGlobalTaskListenerGetRequest(id).send().join().getType()).isEqualTo(id));
        camunda.newUpdateGlobalTaskListenerRequest(id).type(id).eventType(GlobalTaskListenerEventType.COMPLETING).send().join();
        assertThat(camunda.newGlobalTaskListenerSearchRequest().send().join().items()).isNotEmpty();
        // it would otherwise wait for a worker in every other test
        camunda.newDeleteGlobalTaskListenerRequest(id).send().join();
    }

    @Test
    void shouldManageUsersRolesAndGroups() {
        camunda.newCreateUserCommand().username(id).name("Ann").email("ann@example.com").password("a-long-password").send().join();
        camunda.newCreateRoleCommand().roleId(id).name("Role").send().join();
        camunda.newCreateGroupCommand().groupId(id).name("Group").send().join();
        camunda.newCreateMappingRuleCommand().mappingRuleId(id).name("Rule").claimName("team").claimValue(id).send().join();
        soon(() -> camunda.newUserGetRequest(id).send().join());
        soon(() -> camunda.newRoleGetRequest(id).send().join());
        soon(() -> camunda.newGroupGetRequest(id).send().join());
        soon(() -> camunda.newMappingRuleGetRequest(id).send().join());
        camunda.newUpdateUserCommand(id).name("Ann B").email("ann@example.com").send().join();
        camunda.newUpdateRoleCommand(id).name("Role B").description("").send().join();
        camunda.newUpdateGroupCommand(id).name("Group B").description("").send().join();
        camunda.newUpdateMappingRuleCommand(id).name("Rule B").claimName("team").claimValue(id).send().join();

        camunda.newAssignRoleToUserCommand().roleId(id).username(id).send().join();
        camunda.newAssignRoleToGroupCommand().roleId(id).groupId(id).send().join();
        camunda.newAssignRoleToClientCommand().roleId(id).clientId(id).send().join();
        camunda.newAssignRoleToMappingRuleCommand().roleId(id).mappingRuleId(id).send().join();
        camunda.newAssignUserToGroupCommand().username(id).groupId(id).send().join();
        camunda.newAssignClientToGroupCommand().clientId(id).groupId(id).send().join();
        camunda.newAssignMappingRuleToGroupCommand().mappingRuleId(id).groupId(id).send().join();
        assertThat(found(() -> camunda.newUsersByRoleSearchRequest(id).send().join())).hasSize(1);
        assertThat(found(() -> camunda.newGroupsByRoleSearchRequest(id).send().join())).hasSize(1);
        assertThat(found(() -> camunda.newClientsByRoleSearchRequest(id).send().join())).hasSize(1);
        assertThat(found(() -> camunda.newMappingRulesByRoleSearchRequest(id).send().join())).hasSize(1);
        assertThat(found(() -> camunda.newUsersByGroupSearchRequest(id).send().join())).hasSize(1);
        assertThat(found(() -> camunda.newClientsByGroupSearchRequest(id).send().join())).hasSize(1);
        assertThat(found(() -> camunda.newMappingRulesByGroupSearchRequest(id).send().join())).hasSize(1);
        assertThat(found(() -> camunda.newRolesByGroupSearchRequest(id).send().join())).hasSize(1);
        camunda.newUsersSearchRequest().send().join();
        camunda.newRolesSearchRequest().send().join();
        camunda.newGroupsSearchRequest().send().join();
        camunda.newMappingRulesSearchRequest().send().join();

        camunda.newUnassignRoleFromUserCommand().roleId(id).username(id).send().join();
        camunda.newUnassignRoleFromGroupCommand().roleId(id).groupId(id).send().join();
        camunda.newUnassignRoleFromClientCommand().roleId(id).clientId(id).send().join();
        camunda.newUnassignRoleFromMappingRuleCommand().roleId(id).mappingRuleId(id).send().join();
        camunda.newUnassignUserFromGroupCommand().username(id).groupId(id).send().join();
        camunda.newUnassignClientFromGroupCommand().clientId(id).groupId(id).send().join();
        camunda.newUnassignMappingRuleFromGroupCommand().mappingRuleId(id).groupId(id).send().join();
        camunda.newDeleteMappingRuleCommand(id).send().join();
        camunda.newDeleteGroupCommand(id).send().join();
        camunda.newDeleteRoleCommand(id).send().join();
        camunda.newDeleteUserCommand(id).send().join();
    }

    @Test
    void shouldManageTenantsAndPermissions() {
        camunda.newCreateTenantCommand().tenantId(id).name("Tenant").send().join();
        camunda.newCreateUserCommand().username(id).name("Ann").email("ann@example.com").password("a-long-password").send().join();
        camunda.newCreateRoleCommand().roleId(id).name("Role").send().join();
        camunda.newCreateGroupCommand().groupId(id).name("Group").send().join();
        camunda.newCreateMappingRuleCommand().mappingRuleId(id).name("Rule").claimName("team").claimValue(id).send().join();
        soon(() -> camunda.newTenantGetRequest(id).send().join());
        camunda.newUpdateTenantCommand(id).name("Tenant B").description("").send().join();
        camunda.newTenantsSearchRequest().send().join();
        camunda.newAssignUserToTenantCommand().username(id).tenantId(id).send().join();
        camunda.newAssignRoleToTenantCommand().roleId(id).tenantId(id).send().join();
        camunda.newAssignGroupToTenantCommand().groupId(id).tenantId(id).send().join();
        camunda.newAssignClientToTenantCommand().clientId(id).tenantId(id).send().join();
        camunda.newAssignMappingRuleToTenantCommand().mappingRuleId(id).tenantId(id).send().join();
        assertThat(found(() -> camunda.newUsersByTenantSearchRequest(id).send().join())).hasSize(1);
        assertThat(found(() -> camunda.newRolesByTenantSearchRequest(id).send().join())).hasSize(1);
        assertThat(found(() -> camunda.newGroupsByTenantSearchRequest(id).send().join())).hasSize(1);
        assertThat(found(() -> camunda.newClientsByTenantSearchRequest(id).send().join())).hasSize(1);
        assertThat(found(() -> camunda.newMappingRulesByTenantSearchRequest(id).send().join())).hasSize(1);
        camunda.newTenantScopedClusterVariableCreateRequest(id).create(id, "a").send().join();
        soon(() -> camunda.newTenantScopedClusterVariableGetRequest(id).withName(id).send().join());
        camunda.newTenantScopedClusterVariableUpdateRequest(id).update(id, "b").send().join();
        camunda.newTenantScopedClusterVariableDeleteRequest(id).delete(id).send().join();

        long permission = camunda.newCreateAuthorizationCommand().ownerId(id).ownerType(OwnerType.USER).resourceId("*").resourceType(ResourceType.PROCESS_DEFINITION)
                .permissionTypes(PermissionType.READ_PROCESS_DEFINITION).send().join().getAuthorizationKey();
        soon(() -> camunda.newAuthorizationGetRequest(permission).send().join());
        assertThat(camunda.newAuthorizationSearchRequest().filter(filter -> filter.ownerId(id).resourceType(ResourceType.PROCESS_DEFINITION)).send().join().items()).hasSize(1);
        camunda.newUpdateAuthorizationCommand(permission).ownerId(id).ownerType(OwnerType.USER).resourceId("*").resourceType(ResourceType.PROCESS_DEFINITION)
                .permissionTypes(PermissionType.READ_PROCESS_INSTANCE).send().join();
        camunda.newDeleteAuthorizationCommand(permission).send().join();

        camunda.newUnassignUserFromTenantCommand().username(id).tenantId(id).send().join();
        camunda.newUnassignRoleFromTenantCommand().roleId(id).tenantId(id).send().join();
        camunda.newUnassignGroupFromTenantCommand().groupId(id).tenantId(id).send().join();
        camunda.newUnassignClientFromTenantCommand().clientId(id).tenantId(id).send().join();
        camunda.newUnassignMappingRuleFromTenantCommand().mappingRuleId(id).tenantId(id).send().join();
        camunda.newDeleteTenantCommand(id).send().join();
    }

    /** Whatever no test above used, with made-up keys. Camunda may refuse it, but the answer must be Camunda's. */
    @Test
    @Order(Integer.MAX_VALUE)
    void shouldMatchThePublishedList() throws ReflectiveOperationException, IOException {
        Set<String> real = Set.copyOf(recording.used());
        Map<String, String> proof = new TreeMap<>();
        List<String> problems = new ArrayList<>();
        Map<String, FinalCommandStep<?>> longer = longerCommands();
        Map<String, String> published = CoverageList.read("Camunda client").stream().filter(row -> "Gateway".equals(row.offered())).collect(Collectors.toMap(CoverageList.Row::name, CoverageList.Row::proof));
        for (Method method : CamundaClient.class.getMethods()) {
            if (!published.containsKey(method.getName())) {
                continue;
            }
            if (real.contains(method.getName())) {
                proof.put(method.getName(), REAL);
            } else if (FinalCommandStep.class.isAssignableFrom(method.getReturnType()) && !longer.containsKey(method.getName()) && Arrays.stream(method.getParameterTypes()).allMatch(ZeebeCoverageIT::known)) {
                Object request = method.invoke(recording.unrecorded(), Arrays.stream(method.getParameterTypes()).map(ZeebeCoverageIT::madeUp).toArray());
                check(method.getName(), (FinalCommandStep<?>) request, problems);
                proof.put(method.getName(), ANSWERED);
            }
        }
        longer.forEach((name, command) -> {
            check(name, command, problems);
            proof.put(name, ANSWERED);
        });
        Files.writeString(Path.of("target", "coverage.txt"), proof.entrySet().stream().map(entry -> MessageFormat.format("{0}={1}", entry.getKey(), entry.getValue())).collect(Collectors.joining("\n")));

        assertThat(problems).isEmpty();
        assertThat(proof).containsExactlyInAnyOrderEntriesOf(published);
    }

    /** Commands that need more than one made-up value. */
    private static Map<String, FinalCommandStep<?>> longerCommands() {
        CamundaClient client = recording.unrecorded();
        AgentInstanceHistoryItem said = new AgentInstanceHistoryItem().historyItemId("1").loopIteration(1).role(AgentInstanceHistoryRole.CONFIGURATION).model("m").provider("p").systemPrompt(List.of(AgentInstanceHistoryContent.text("be brief"))).content(List.of(AgentInstanceHistoryContent.text("hello"))).producedAt(OffsetDateTime.now());
        Map<String, FinalCommandStep<?>> commands = new HashMap<>();
        commands.put("newActivateAdHocSubProcessActivitiesCommand", client.newActivateAdHocSubProcessActivitiesCommand("1").activateElement("tool"));
        commands.put("newResolveSecretsCommand", client.newResolveSecretsCommand().reference("camunda.secrets.none"));
        commands.put("newUpdateTimeoutCommand", client.newUpdateTimeoutCommand(1L).timeout(Duration.ofMinutes(1)));
        commands.put("newCreateAgentInstanceCommand", client.newCreateAgentInstanceCommand().elementInstanceKey(1L).jobKey(1L).jobLeaseToken("t").history(List.of(said)));
        commands.put("newUpdateAgentInstanceCommand", client.newUpdateAgentInstanceCommand(1L).elementInstanceKey(1L).jobKey(1L).jobLeaseToken("t"));
        return commands;
    }

    private static void check(String name, FinalCommandStep<?> request, List<String> problems) {
        try {
            request.send().join();
        } catch (ProblemException e) {
            // our own refusals have no title
            if (e.details() == null || e.details().getTitle() == null) {
                problems.add(MessageFormat.format("{0}: refused by the orchestrator: {1}", name, e.getMessage()));
            }
        } catch (RuntimeException e) {
            problems.add(MessageFormat.format("{0}: {1}", name, e));
        }
    }

    private static final Map<Class<?>, Object> MADE_UP = Map.of(String.class, "1", long.class, 1L, Long.class, 1L, int.class, 1, OffsetDateTime.class, OffsetDateTime.now());

    private static boolean known(Class<?> type) {
        return MADE_UP.containsKey(type);
    }

    private static Object madeUp(Class<?> type) {
        return MADE_UP.get(type);
    }

    private long deploy(String model) {
        return camunda.newDeployResourceCommand().addResourceStringUtf8(model, MessageFormat.format("{0}.bpmn", UUID.randomUUID())).send().join().getProcesses().getFirst().getProcessDefinitionKey();
    }

    private long start() {
        return camunda.newCreateInstanceCommand().bpmnProcessId(id).latestVersion().send().join().getProcessInstanceKey();
    }

    /** Camunda's searches see changes a moment later. */
    private static void soon(ThrowingRunnable check) {
        await().atMost(SOON).pollInterval(Duration.ofMillis(200)).ignoreExceptions().untilAsserted(check);
    }

    private static <T> List<T> found(Supplier<SearchResponse<T>> search) {
        return await().atMost(SOON).pollInterval(Duration.ofMillis(200)).ignoreExceptions().until(() -> search.get().items(), items -> !items.isEmpty());
    }
}
