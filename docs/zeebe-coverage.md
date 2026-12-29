# What Camunda offers, and how to get it here

Measured against Camunda 8.10.16. `ZeebeCoverageTest` reads the lists below and fails when Camunda's client or gRPC API has something they don't mention, so an upgrade cannot add a feature unnoticed. `ZeebeCoverageIT` runs Camunda's own Java client through the orchestrator against a real Camunda and compares the outcome with the last column.

**Where a feature is offered**

| | |
|---|---|
| Gateway | Camunda's REST API, mirrored below `/v1/environments/<environment>/camunda/v2`. Camunda's documentation applies unchanged. |
| Lease API | `/v1/leases/...` or gRPC. The only way to answer a job, because it keeps jobs from running twice. |
| Orchestrator | Done by the orchestrator for all workers, which get their jobs from a broker. |
| Client libraries | Workers written with the libraries of this project. |

**How it was checked**

| | |
|---|---|
| real data | A test runs it with real data, and most check the result. |
| answered by Camunda | A test sends it with made-up values, and Camunda itself answers, often with "not found". This shows that the call gets through, not that every option works. |

**Use Camunda's own client for everything but jobs.** Give it the gateway's address and a token of the orchestrator:

```java
CamundaClient.newClientBuilder()
    .restAddress(URI.create("https://orchestrator.example.com/v1/environments/default/camunda"))
    .preferRestOverGrpc(true)
    .credentialsProvider(new BearerToken(token)) // sets the header "Authorization: Bearer <token>"
    .build();
```

`RecordingClient` in the tests of `orchestrator-app` contains such a `BearerToken`.

Good to know:

- **Closed until an administrator opens them** with `services.camunda.environments.<name>.gateway-areas`: Camunda's secrets (`SECRETS`), its clock (`CLOCK`), changes to users and permissions (`IDENTITY`), and administration of the cluster (`RECOVERY`).
- **Administration of the whole cluster** (topology, backups, exporting, rebalancing, restore) is a separate API of Camunda, mirrored below `/v1/environments/<environment>/camunda/cluster/v2`. Camunda has separate users for it: set `cluster-auth`. Of this API, only the status and the topology are tested.
- **Zeebe's gRPC commands are offered over REST.** The orchestrator's own gRPC API is for registering workers and answering jobs.
- **A call may take 2 minutes** (`gateway-timeout`), for callers that start a process and wait for its result.

## Camunda client

| Method of `CamundaClient` | Offered by | Checked with |
|---|---|---|
| `close` | Not a feature of Camunda | - |
| `getConfiguration` | Not a feature of Camunda | - |
| `newActivateAdHocSubProcessActivitiesCommand` | Gateway | answered by Camunda |
| `newActivateJobsCommand` | Orchestrator | `NoAccidentalRerunIT` |
| `newAgentDefinitionGetRequest` | Gateway | answered by Camunda |
| `newAgentDefinitionSearchRequest` | Gateway | answered by Camunda |
| `newAgentInstanceGetRequest` | Gateway | answered by Camunda |
| `newAgentInstanceHistorySearchRequest` | Gateway | answered by Camunda |
| `newAgentInstanceSearchRequest` | Gateway | answered by Camunda |
| `newAssignClientToGroupCommand` | Gateway | real data |
| `newAssignClientToTenantCommand` | Gateway | real data |
| `newAssignGroupToTenantCommand` | Gateway | real data |
| `newAssignMappingRuleToGroupCommand` | Gateway | real data |
| `newAssignMappingRuleToTenantCommand` | Gateway | real data |
| `newAssignProcessInstanceBusinessIdCommand` | Gateway | real data |
| `newAssignRoleToClientCommand` | Gateway | real data |
| `newAssignRoleToGroupCommand` | Gateway | real data |
| `newAssignRoleToMappingRuleCommand` | Gateway | real data |
| `newAssignRoleToTenantCommand` | Gateway | real data |
| `newAssignRoleToUserCommand` | Gateway | real data |
| `newAssignUserTaskCommand` | Gateway | real data |
| `newAssignUserToGroupCommand` | Gateway | real data |
| `newAssignUserToTenantCommand` | Gateway | real data |
| `newAuditLogGetRequest` | Gateway | answered by Camunda |
| `newAuditLogSearchRequest` | Gateway | answered by Camunda |
| `newAuthorizationGetRequest` | Gateway | real data |
| `newAuthorizationSearchRequest` | Gateway | real data |
| `newBatchOperationGetRequest` | Gateway | real data |
| `newBatchOperationItemsSearchRequest` | Gateway | real data |
| `newBatchOperationSearchRequest` | Gateway | real data |
| `newBroadcastSignalCommand` | Gateway | real data |
| `newCancelBatchOperationCommand` | Gateway | answered by Camunda |
| `newCancelInstanceCommand` | Gateway | real data |
| `newClientsByGroupSearchRequest` | Gateway | real data |
| `newClientsByRoleSearchRequest` | Gateway | real data |
| `newClientsByTenantSearchRequest` | Gateway | real data |
| `newClusterVariableSearchRequest` | Gateway | real data |
| `newCompleteCommand` | Lease API | `JavaClientIT` |
| `newCompleteUserTaskCommand` | Gateway | real data |
| `newCorrelateMessageCommand` | Gateway | real data |
| `newCorrelatedMessageSubscriptionSearchRequest` | Gateway | real data |
| `newCreateAgentInstanceCommand` | Gateway | answered by Camunda |
| `newCreateAuthorizationCommand` | Gateway | real data |
| `newCreateBatchOperationCommand` | Gateway | real data |
| `newCreateDocumentBatchCommand` | Gateway | real data |
| `newCreateDocumentCommand` | Gateway | real data |
| `newCreateDocumentLinkCommand` | Gateway | answered by Camunda |
| `newCreateGlobalTaskListenerRequest` | Gateway | real data |
| `newCreateGroupCommand` | Gateway | real data |
| `newCreateInstanceCommand` | Gateway | real data |
| `newCreateMappingRuleCommand` | Gateway | real data |
| `newCreateRoleCommand` | Gateway | real data |
| `newCreateTenantCommand` | Gateway | real data |
| `newCreateUserCommand` | Gateway | real data |
| `newDecisionDefinitionGetRequest` | Gateway | real data |
| `newDecisionDefinitionGetXmlRequest` | Gateway | real data |
| `newDecisionDefinitionSearchRequest` | Gateway | real data |
| `newDecisionInstanceGetRequest` | Gateway | real data |
| `newDecisionInstanceSearchRequest` | Gateway | real data |
| `newDecisionRequirementsGetRequest` | Gateway | real data |
| `newDecisionRequirementsGetXmlRequest` | Gateway | real data |
| `newDecisionRequirementsSearchRequest` | Gateway | real data |
| `newDeleteAuthorizationCommand` | Gateway | real data |
| `newDeleteDecisionInstanceCommand` | Gateway | real data |
| `newDeleteDocumentCommand` | Gateway | real data |
| `newDeleteGlobalTaskListenerRequest` | Gateway | real data |
| `newDeleteGroupCommand` | Gateway | real data |
| `newDeleteMappingRuleCommand` | Gateway | real data |
| `newDeleteProcessInstanceCommand` | Gateway | real data |
| `newDeleteResourceCommand` | Gateway | real data |
| `newDeleteRoleCommand` | Gateway | real data |
| `newDeleteTenantCommand` | Gateway | real data |
| `newDeleteUserCommand` | Gateway | real data |
| `newDeployCommand` | Use `newDeployResourceCommand` | deprecated by Camunda |
| `newDeployResourceCommand` | Gateway | real data |
| `newDocumentContentGetRequest` | Gateway | real data |
| `newElementInstanceGetRequest` | Gateway | real data |
| `newElementInstanceSearchRequest` | Gateway | real data |
| `newElementInstanceWaitStateSearchRequest` | Gateway | answered by Camunda |
| `newEvaluateConditionalCommand` | Gateway | real data |
| `newEvaluateDecisionCommand` | Gateway | real data |
| `newEvaluateExpressionCommand` | Gateway | real data |
| `newFailCommand` | Lease API | `JavaClientIT` |
| `newFormGetRequest` | Gateway | real data |
| `newGlobalJobStatisticsRequest` | Gateway | real data |
| `newGlobalTaskListenerGetRequest` | Gateway | real data |
| `newGlobalTaskListenerSearchRequest` | Gateway | real data |
| `newGloballyScopedClusterVariableCreateRequest` | Gateway | real data |
| `newGloballyScopedClusterVariableDeleteRequest` | Gateway | real data |
| `newGloballyScopedClusterVariableGetRequest` | Gateway | real data |
| `newGloballyScopedClusterVariableUpdateRequest` | Gateway | real data |
| `newGroupGetRequest` | Gateway | real data |
| `newGroupsByRoleSearchRequest` | Gateway | real data |
| `newGroupsByTenantSearchRequest` | Gateway | real data |
| `newGroupsSearchRequest` | Gateway | real data |
| `newIncidentGetRequest` | Gateway | real data |
| `newIncidentProcessInstanceStatisticsByDefinitionRequest` | Gateway | answered by Camunda |
| `newIncidentProcessInstanceStatisticsByErrorRequest` | Gateway | real data |
| `newIncidentSearchRequest` | Gateway | real data |
| `newIncidentsByElementInstanceSearchRequest` | Gateway | real data |
| `newIncidentsByProcessInstanceSearchRequest` | Gateway | real data |
| `newJobErrorStatisticsRequest` | Gateway | real data |
| `newJobSearchRequest` | Gateway | real data |
| `newJobTimeSeriesStatisticsRequest` | Gateway | real data |
| `newJobTypeStatisticsRequest` | Gateway | real data |
| `newJobWorkerStatisticsRequest` | Gateway | real data |
| `newListSecretsCommand` | Gateway | answered by Camunda |
| `newMappingRuleGetRequest` | Gateway | real data |
| `newMappingRulesByGroupSearchRequest` | Gateway | real data |
| `newMappingRulesByRoleSearchRequest` | Gateway | real data |
| `newMappingRulesByTenantSearchRequest` | Gateway | real data |
| `newMappingRulesSearchRequest` | Gateway | real data |
| `newMessageSubscriptionSearchRequest` | Gateway | real data |
| `newMigrateProcessInstanceCommand` | Gateway | real data |
| `newModifyProcessInstanceCommand` | Gateway | real data |
| `newOwnAuthorizationSearchRequest` | Gateway | answered by Camunda |
| `newPinClockCommand` | Gateway | answered by Camunda |
| `newProcessDefinitionElementStatisticsRequest` | Gateway | real data |
| `newProcessDefinitionGetFormRequest` | Gateway | answered by Camunda |
| `newProcessDefinitionGetRequest` | Gateway | real data |
| `newProcessDefinitionGetXmlRequest` | Gateway | real data |
| `newProcessDefinitionInstanceStatisticsRequest` | Gateway | real data |
| `newProcessDefinitionInstanceVersionStatisticsRequest` | Gateway | real data |
| `newProcessDefinitionMessageSubscriptionStatisticsRequest` | Gateway | real data |
| `newProcessDefinitionSearchRequest` | Gateway | real data |
| `newProcessInstanceElementStatisticsRequest` | Gateway | real data |
| `newProcessInstanceGetCallHierarchyRequest` | Gateway | real data |
| `newProcessInstanceGetRequest` | Gateway | real data |
| `newProcessInstanceSearchRequest` | Gateway | real data |
| `newProcessInstanceSequenceFlowsRequest` | Gateway | real data |
| `newProcessInstanceWaitStateStatisticsRequest` | Gateway | answered by Camunda |
| `newPublishMessageCommand` | Gateway | real data |
| `newResetClockCommand` | Gateway | answered by Camunda |
| `newResolveIncidentCommand` | Gateway | real data |
| `newResolveProcessInstanceIncidentsCommand` | Gateway | real data |
| `newResolveSecretsCommand` | Gateway | answered by Camunda |
| `newResourceContentBinaryGetRequest` | Gateway | answered by Camunda |
| `newResourceContentGetRequest` | Gateway | answered by Camunda |
| `newResourceGetRequest` | Gateway | answered by Camunda |
| `newResourceSearchRequest` | Gateway | real data |
| `newResumeBatchOperationCommand` | Gateway | answered by Camunda |
| `newResumeProcessInstanceCommand` | Gateway | real data |
| `newRoleGetRequest` | Gateway | real data |
| `newRolesByGroupSearchRequest` | Gateway | real data |
| `newRolesByTenantSearchRequest` | Gateway | real data |
| `newRolesSearchRequest` | Gateway | real data |
| `newSetVariablesCommand` | Gateway | real data |
| `newStatusRequest` | Gateway | real data |
| `newStreamJobsCommand` | Orchestrator | `ZeebeJobsIT` |
| `newSuspendBatchOperationCommand` | Gateway | answered by Camunda |
| `newSuspendProcessInstanceCommand` | Gateway | real data |
| `newTenantGetRequest` | Gateway | real data |
| `newTenantScopedClusterVariableCreateRequest` | Gateway | real data |
| `newTenantScopedClusterVariableDeleteRequest` | Gateway | real data |
| `newTenantScopedClusterVariableGetRequest` | Gateway | real data |
| `newTenantScopedClusterVariableUpdateRequest` | Gateway | real data |
| `newTenantsSearchRequest` | Gateway | real data |
| `newThrowErrorCommand` | Lease API | `JavaClientIT` |
| `newTopologyRequest` | Gateway | real data |
| `newUnassignClientFromGroupCommand` | Gateway | real data |
| `newUnassignClientFromTenantCommand` | Gateway | real data |
| `newUnassignGroupFromTenantCommand` | Gateway | real data |
| `newUnassignMappingRuleFromGroupCommand` | Gateway | real data |
| `newUnassignMappingRuleFromTenantCommand` | Gateway | real data |
| `newUnassignRoleFromClientCommand` | Gateway | real data |
| `newUnassignRoleFromGroupCommand` | Gateway | real data |
| `newUnassignRoleFromMappingRuleCommand` | Gateway | real data |
| `newUnassignRoleFromTenantCommand` | Gateway | real data |
| `newUnassignRoleFromUserCommand` | Gateway | real data |
| `newUnassignUserFromGroupCommand` | Gateway | real data |
| `newUnassignUserFromTenantCommand` | Gateway | real data |
| `newUnassignUserTaskCommand` | Gateway | real data |
| `newUpdateAgentInstanceCommand` | Gateway | answered by Camunda |
| `newUpdateAuthorizationCommand` | Gateway | real data |
| `newUpdateGlobalTaskListenerRequest` | Gateway | real data |
| `newUpdateGroupCommand` | Gateway | real data |
| `newUpdateJobCommand` | Gateway | real data |
| `newUpdateJobPriorityCommand` | Gateway | real data |
| `newUpdateMappingRuleCommand` | Gateway | real data |
| `newUpdateRetriesCommand` | Gateway | real data |
| `newUpdateRoleCommand` | Gateway | real data |
| `newUpdateTenantCommand` | Gateway | real data |
| `newUpdateTimeoutCommand` | Gateway | answered by Camunda |
| `newUpdateUserCommand` | Gateway | real data |
| `newUpdateUserTaskCommand` | Gateway | real data |
| `newUsageMetricsRequest` | Gateway | real data |
| `newUserGetRequest` | Gateway | real data |
| `newUserTaskAuditLogSearchRequest` | Gateway | real data |
| `newUserTaskEffectiveVariableSearchRequest` | Gateway | real data |
| `newUserTaskGetFormRequest` | Gateway | real data |
| `newUserTaskGetRequest` | Gateway | real data |
| `newUserTaskSearchRequest` | Gateway | real data |
| `newUserTaskVariableSearchRequest` | Gateway | real data |
| `newUsersByGroupSearchRequest` | Gateway | real data |
| `newUsersByRoleSearchRequest` | Gateway | real data |
| `newUsersByTenantSearchRequest` | Gateway | real data |
| `newUsersSearchRequest` | Gateway | real data |
| `newVariableGetRequest` | Gateway | real data |
| `newVariableSearchRequest` | Gateway | real data |
| `newWorker` | Client libraries | `JavaClientIT` |

## Zeebe gRPC

| Call | Offered by | Checked in |
|---|---|---|
| `ActivateJobs` | Orchestrator | `NoAccidentalRerunIT` |
| `AssignProcessInstanceBusinessId` | Gateway | `ZeebeCoverageIT` |
| `BroadcastSignal` | Gateway | `ZeebeCoverageIT` |
| `CancelProcessInstance` | Gateway | `ZeebeCoverageIT` |
| `CompleteJob` | Lease API | `JavaClientIT` |
| `CreateProcessInstance` | Gateway | `ZeebeCoverageIT` |
| `CreateProcessInstanceWithResult` | Gateway | `ZeebeCoverageIT` |
| `DeleteResource` | Gateway | `ZeebeCoverageIT` |
| `DeployProcess` | Gateway | `ZeebeCoverageIT` |
| `DeployResource` | Gateway | `ZeebeCoverageIT` |
| `EvaluateConditional` | Gateway | `ZeebeCoverageIT` |
| `EvaluateDecision` | Gateway | `ZeebeCoverageIT` |
| `FailJob` | Lease API | `JavaClientIT` |
| `MigrateProcessInstance` | Gateway | `ZeebeCoverageIT` |
| `ModifyProcessInstance` | Gateway | `ZeebeCoverageIT` |
| `PublishMessage` | Gateway | `ZeebeCoverageIT` |
| `ResolveIncident` | Gateway | `ZeebeCoverageIT` |
| `SetVariables` | Gateway | `ZeebeCoverageIT` |
| `StreamActivatedJobs` | Orchestrator | `ZeebeJobsIT` |
| `ThrowError` | Lease API | `JavaClientIT` |
| `Topology` | Gateway | `ZeebeCoverageIT` |
| `UpdateJobPriority` | Gateway | `ZeebeCoverageIT` |
| `UpdateJobRetries` | Gateway | `ZeebeCoverageIT` |
| `UpdateJobTimeout` | Gateway | `ZeebeCoverageIT` |
