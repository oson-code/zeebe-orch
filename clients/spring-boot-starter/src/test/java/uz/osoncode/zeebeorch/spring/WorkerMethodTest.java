package uz.osoncode.zeebeorch.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.camunda.client.CamundaClient;
import io.camunda.client.annotation.Document;
import io.camunda.client.api.CamundaFuture;
import io.camunda.client.api.command.ClientException;
import io.camunda.client.api.response.ActivatedJob;
import io.camunda.client.api.response.DocumentReferenceResponse;
import io.camunda.client.api.response.UserTaskProperties;
import io.camunda.client.api.search.enums.ListenerEventType;
import io.camunda.client.api.worker.JobClient;
import io.camunda.client.exception.CamundaError;
import io.camunda.client.jobhandling.DocumentContext;
import io.camunda.client.jobhandling.result.AdHocSubProcessResultFunction;
import io.camunda.client.jobhandling.result.UserTaskResultFunction;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.MergedAnnotations;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.CamundaApi;
import uz.osoncode.zeebeorch.client.Job;
import uz.osoncode.zeebeorch.client.OutcomeUnknownException;
import uz.osoncode.zeebeorch.client.StubOrchestrator;
import uz.osoncode.zeebeorch.transport.envelope.JobDetails;
import uz.osoncode.zeebeorch.transport.envelope.JobEnvelope;
import uz.osoncode.zeebeorch.transport.envelope.JobKind;

/** What a worker method may take, return and throw. */
class WorkerMethodTest {

    private static final Map<String, Object> ORDER = Map.of("amount", 150, "customer", "Ann", "items", List.of(Map.of("sku", "a-1", "count", 2)));
    private static final Map<String, Object> INVOICE = Map.of("camunda.document.type", "camunda", "documentId", "d 1", "storeId", "in-memory", "contentHash", "h+1",
            "metadata", Map.of("fileName", "invoice.pdf", "size", 12, "contentType", "application/pdf", "customProperties", Map.of("page", 1)));

    private static final String UPLOADED = """
            {"failedDocuments": [], "createdDocuments": [{"camunda.document.type": "camunda", "documentId": "d-1", "storeId": "in-memory", "contentHash": "h-1",
              "metadata": {"fileName": "bill.pdf", "contentType": "application/pdf", "size": 4, "expiresAt": null, "processDefinitionId": null, "processInstanceKey": null, "customProperties": {}}}]}""";
    private static final String NOT_UPLOADED = """
            {"failedDocuments": [{"fileName": "bill.pdf", "status": 507, "title": "full", "detail": "the store is full"}], "createdDocuments": []}""";

    private final StubOrchestrator orchestrator = new StubOrchestrator();
    private final CamundaGateway gateway = new CamundaGateway(new ZeebeOrchProperties(MessageFormat.format("{0}/", orchestrator.url()), "secret", "default", "acme", null, Duration.ofSeconds(5), true, Map.of()));
    private final Workers workers = new Workers();

    record Item(String sku, int count) {
    }

    record Order(int amount, String customer, List<Item> items) {
    }

    record Receipt(String receipt, int charged) {
    }

    record Bill(DocumentContext bill, int charged) {
    }

    /** The workers of the tests. Each keeps what it was given. */
    static class Workers {

        private Object[] seen;

        void ours(@Variable int amount, @Variable("customer") String name, @Variable List<Item> items, @VariablesAsType Order order, @CustomHeaders Map<String, String> headers, @JobKey long key,
                  @ProcessInstanceKey String instance, @RootProcessInstanceKey Long root, @ElementInstanceKey long element, @ProcessDefinitionKey Long definition) {
            seen = new Object[]{amount, name, items, order, headers, key, instance, root, element, definition};
        }

        void camundas(@io.camunda.client.annotation.Variable int amount, @io.camunda.client.annotation.Variable(name = "customer") String name, @io.camunda.client.annotation.Variable List<Item> items,
                      @io.camunda.client.annotation.VariablesAsType Order order, @io.camunda.client.annotation.CustomHeaders Map<String, String> headers, @io.camunda.client.annotation.JobKey long key,
                      @io.camunda.client.annotation.ProcessInstanceKey String instance, @io.camunda.client.annotation.RootProcessInstanceKey Long root,
                      @io.camunda.client.annotation.ElementInstanceKey long element, @io.camunda.client.annotation.ProcessDefinitionKey Long definition) {
            seen = new Object[]{amount, name, items, order, headers, key, instance, root, element, definition};
        }

        void whole(Job job, JobDetails details, JobEnvelope envelope, CamundaApi camunda, ActivatedJob activated) {
            seen = new Object[]{job, details, envelope, camunda, activated};
        }

        void optional(@Variable String note, @Variable Integer count) {
            seen = new Object[]{note, count};
        }

        void required(@Variable(optional = false) String note) {
            seen = new Object[]{note};
        }

        void primitive(@Variable int count) {
            seen = new Object[]{count};
        }

        void userTask(UserTaskProperties task) {
            seen = new Object[]{task};
        }

        void documents(@Document DocumentReferenceResponse invoice, @Document("invoice") List<DocumentReferenceResponse> all, @Document(name = "invoice") DocumentContext context) {
            seen = new Object[]{invoice, all, context};
        }

        void requiredDocument(@Document(optional = false) DocumentReferenceResponse invoice) {
            seen = new Object[]{invoice};
        }

        Map<String, Object> map() {
            return Map.of("receipt", "r-1", "charged", 150);
        }

        Receipt object() {
            return new Receipt("r-1", 150);
        }

        String text() {
            return "{\"receipt\": \"r-1\", \"charged\": 150}";
        }

        InputStream stream() {
            return new ByteArrayInputStream(text().getBytes(StandardCharsets.UTF_8));
        }

        Answer answer() {
            return Answer.complete(map());
        }

        void nothing() {
        }

        Receipt none() {
            return null;
        }

        String notJson() {
            return "done";
        }

        UserTaskResultFunction deny() {
            return result -> result.deny(true, "too expensive");
        }

        UserTaskResultFunction correct() {
            return result -> result.correctAssignee("ann").correctCandidateGroups(List.of("sales")).clearDueDate().correctPriority(80);
        }

        AdHocSubProcessResultFunction choose() {
            return AdHocSubProcessResultFunction.withVariables(new Receipt("r-1", 150),
                    result -> result.activateElement("call").variables(Map.of("phone", "1")).activateElement("mail").variable("to", "ann").cancelRemainingInstances(true));
        }

        void businessError() {
            throw CamundaError.bpmnError("NO_MONEY", "the card is empty", new Receipt("none", 0));
        }

        void jobError() {
            throw CamundaError.jobError("try later", Map.of("reason", "busy"), 5, Duration.ofSeconds(30));
        }

        void growingPause() {
            throw CamundaError.jobError("try later", null, null, retries -> Duration.ofSeconds(retries));
        }

        void broken() {
            throw new NoClassDefFoundError("a/missing/Library");
        }

        void otherError() throws IOException {
            throw new IOException("disk full");
        }

        void byHand(JobClient client, ActivatedJob job) {
            client.newCompleteCommand(job).variables(object()).send().join();
        }

        void byHandWithWholeClient(CamundaClient client, ActivatedJob job) {
            client.newCompleteCommand(job.getKey()).variables(map()).send().join();
        }

        void byHandFailing(JobClient client, ActivatedJob job) {
            client.newFailCommand(job).retries(2).retryBackoff(Duration.ofSeconds(30)).errorMessage("busy").variable("reason", "night").send().join();
        }

        void byHandWithError(JobClient client, @JobKey long key) {
            client.newThrowErrorCommand(key).errorCode("NO_MONEY").errorMessage("the card is empty").variables("{\"left\": 3}").send().join();
        }

        void byHandDenying(JobClient client, ActivatedJob job) {
            client.newCompleteCommand(job).withResult(result -> result.forUserTask().deny(true, "too expensive").correctPriority(80)).send().join();
        }

        void byHandChoosing(JobClient client, ActivatedJob job) {
            client.newCompleteCommand(job).withBusinessId("order-8").withResult(result -> result.forAdHocSubProcess().activateElement("call").variable("phone", "1").cancelRemainingInstances(true)).send().join();
        }

        void byHandTwice(JobClient client, ActivatedJob job) {
            client.newCompleteCommand(job).send().join();
            seen = new Object[]{client.newFailCommand(job).retries(0).send()};
        }

        void anotherJob(JobClient client) {
            client.newCompleteCommand(5);
        }

        void takingJobs(JobClient client) {
            client.newActivateJobsCommand();
        }

        void message(CamundaClient client) {
            client.newPublishMessageCommand().messageName("paid").correlationKey("order-7").send().join();
            client.close();
            client.newPublishMessageCommand().messageName("paid").correlationKey("order-8").send().join();
        }

        void neverEnding(@Variable String customer) {
        }

        Receipt lostResult(Job job) {
            return object();
        }

        Bill bill() {
            return new Bill(DocumentContext.result().addDocument("bill.pdf", document -> document.content("%PDF").contentType("application/pdf")).build(), 150);
        }

        Map<String, Object> billInAMap() {
            return Map.of("bill", bill().bill(), "charged", 150);
        }

        Map<String, Object> sameDocuments(@Document("invoice") DocumentContext invoice) {
            return Map.of("invoice", invoice);
        }

        void unmarked(String customer) {
        }

        List<String> list() {
            return List.of();
        }

        int number() {
            return 1;
        }

        Optional<Receipt> maybe() {
            return Optional.empty();
        }

        CompletableFuture<Receipt> later() {
            return new CompletableFuture<>();
        }

        DocumentContext upload() {
            return null;
        }
    }

    @AfterEach
    void stop() {
        gateway.destroy();
        orchestrator.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ours", "camundas"})
    void shouldFillMarkedParameters_whoeverTheAnnotationsAreFrom(String method) throws Exception {
        List<Item> items = List.of(new Item("a-1", 2));

        run(method, orchestrator.job(ORDER));

        assertThat(workers.seen).containsExactly(150, "Ann", items, new Order(150, "Ann", items), Map.of("region", "eu"), StubOrchestrator.JOB_KEY, "11", 12L, 14L, 13L);
    }

    @Test
    void shouldFillParametersByTheirType() throws Exception {
        Job job = orchestrator.job(ORDER);

        run("whole", job);

        assertThat(workers.seen).startsWith(job, job.details(), job.envelope(), job.camunda());
        assertThat(workers.seen[4]).isInstanceOf(ActivatedJob.class);
    }

    @Test
    void shouldShowTheJobAsCamundaDoes() throws Exception {
        run("whole", orchestrator.job(ORDER));

        ActivatedJob job = (ActivatedJob) workers.seen[4];
        assertThat(job.getKey()).isEqualTo(StubOrchestrator.JOB_KEY);
        assertThat(job.getType()).isEqualTo("charge");
        assertThat(job.getProcessInstanceKey()).isEqualTo(11);
        assertThat(job.getRootProcessInstanceKey()).isEqualTo(12);
        assertThat(job.getProcessDefinitionKey()).isEqualTo(13);
        assertThat(job.getProcessDefinitionVersion()).isEqualTo(4);
        assertThat(job.getElementInstanceKey()).isEqualTo(14);
        assertThat(job.getElementId()).isEqualTo("pay");
        assertThat(job.getBpmnProcessId()).isEqualTo("order");
        assertThat(job.getRetries()).isEqualTo(3);
        assertThat(job.getPriority()).isEqualTo(50);
        assertThat(job.getDeadline()).isEqualTo(StubOrchestrator.DEADLINE.toEpochMilli());
        assertThat(job.getTags()).containsExactly("vip");
        assertThat(job.getBusinessId()).isEqualTo("order-7");
        assertThat(job.getTenantId()).isEqualTo("acme");
        assertThat(job.getPhysicalTenantId()).isEqualTo("default");
        assertThat(job.getCustomHeaders()).isEqualTo(Map.of("region", "eu"));
        assertThat(job.getListenerEventType()).isEqualTo(ListenerEventType.UNSPECIFIED);
        assertThat(job.getUserTask()).isNull();
        assertThat(job.getJobLeaseToken()).as("only the orchestrator may settle the job").isNull();
        assertThat(job.getVariablesAsMap()).isEqualTo(ORDER);
        assertThat(job.getVariablesAsType(Order.class).customer()).isEqualTo("Ann");
        assertThat(job.getVariable("customer")).isEqualTo("Ann");
        assertThatThrownBy(() -> job.getVariable("missing")).isInstanceOf(ClientException.class).hasMessageContaining("missing");
        assertThat(JsonMapper.shared().readValue(job.getVariables(), Map.class)).isEqualTo(ORDER);
        assertThat(JsonMapper.shared().readTree(job.toJson()).get("key").asLong()).isEqualTo(StubOrchestrator.JOB_KEY);
        assertThat(job.toString()).contains("charge").doesNotContain("Ann");
    }

    @ParameterizedTest
    @EnumSource(JobKind.class)
    void shouldKnowEveryKindOfJob(JobKind kind) throws Exception {
        run("whole", orchestrator.job(StubOrchestrator.details(kind, "ASSIGNING", null), Map.of()));

        assertThat(((ActivatedJob) workers.seen[4]).getKind().name()).isEqualTo(kind.name());
        assertThat(((ActivatedJob) workers.seen[4]).getListenerEventType()).isEqualTo(ListenerEventType.ASSIGNING);
    }

    @Test
    void shouldShowTheUserTask_whenTheJobIsAListener() throws Exception {
        Map<String, Object> fields = Map.of("userTaskKey", "77", "assignee", "ann", "priority", 40, "candidateGroups", List.of("sales"), "dueDate", "2030-01-02T03:04:05+05:00", "action", "assign");

        run("userTask", orchestrator.job(StubOrchestrator.details(JobKind.TASK_LISTENER, "ASSIGNING", fields), Map.of()));

        UserTaskProperties task = (UserTaskProperties) workers.seen[0];
        assertThat(task.getUserTaskKey()).isEqualTo(77);
        assertThat(task.getAssignee()).isEqualTo("ann");
        assertThat(task.getPriority()).isEqualTo(40);
        assertThat(task.getCandidateGroups()).containsExactly("sales");
        assertThat(task.getDueDate()).isAtSameInstantAs(OffsetDateTime.parse("2030-01-02T03:04:05+05:00"));
        assertThat(task.getFollowUpDate()).isNull();
        assertThat(task).hasToString("UserTaskProperties").isEqualTo(task);
    }

    @Test
    void shouldGiveNull_whenAnOptionalVariableIsMissing() throws Exception {
        run("optional", orchestrator.job(Map.of()));

        assertThat(workers.seen).containsExactly(null, null);
    }

    @ParameterizedTest
    @ValueSource(strings = {"required", "primitive", "requiredDocument"})
    void shouldNotStartTheWork_whenSomethingRequiredIsMissing(String method) {
        assertThatIllegalArgumentException().isThrownBy(() -> run(method, orchestrator.job(Map.of()))).withMessageContaining("variable");
        assertThat(workers.seen).isNull();
    }

    @Test
    void shouldNotTellTheValue_whenAVariableHasTheWrongType() {
        assertThatIllegalArgumentException().isThrownBy(() -> run("primitive", orchestrator.job(Map.of("count", "4111-1111"))))
                .withMessageContaining("count").withMessageNotContaining("4111").withNoCause();
    }

    @Test
    void shouldReadDocuments() throws Exception {
        run("documents", orchestrator.job(Map.of("invoice", INVOICE)));

        DocumentReferenceResponse invoice = (DocumentReferenceResponse) workers.seen[0];
        assertThat(invoice.getDocumentType()).isEqualTo("camunda");
        assertThat(invoice.getDocumentId()).isEqualTo("d 1");
        assertThat(invoice.getMetadata().getFileName()).isEqualTo("invoice.pdf");
        assertThat(invoice.getMetadata().getSize()).isEqualTo(12);
        assertThat(invoice.getMetadata().getCustomProperties()).isEqualTo(Map.of("page", 1));
        assertThat((List<?>) workers.seen[1]).hasSize(1);
        DocumentContext.DocumentEntry entry = ((DocumentContext) workers.seen[2]).getDocuments().getFirst();
        orchestrator.reply("%PDF".getBytes(StandardCharsets.UTF_8));
        assertThat(entry.getDocumentInputStream()).hasContent("%PDF");
        assertThat(orchestrator.next().path()).isEqualTo("/camunda/v2/documents/d%201?storeId=in-memory&contentHash=h%2B1");
        orchestrator.reply("{\"url\": \"https://store/d1\", \"expiresAt\": \"2030-01-02T03:04:05Z\"}".getBytes(StandardCharsets.UTF_8));
        assertThat(entry.getDocumentLink().getUrl()).isEqualTo("https://store/d1");
        assertThat(orchestrator.next()).extracting(StubOrchestrator.Request::method, StubOrchestrator.Request::path).containsExactly("POST", "/camunda/v2/documents/d%201/links?storeId=in-memory&contentHash=h%2B1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"map", "object", "text", "stream", "answer"})
    void shouldSendTheResultAsVariables(String method) throws Exception {
        StubOrchestrator.Request sent = sent(method);

        assertThat(sent.path()).endsWith("/complete");
        assertThat(sent.body().at("/result/variables")).isEqualTo(JsonMapper.shared().valueToTree(Map.of("receipt", "r-1", "charged", 150)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"nothing", "none"})
    void shouldFinishTheJob_whenThereIsNoResult(String method) throws Exception {
        StubOrchestrator.Request sent = sent(method);

        assertThat(sent.path()).endsWith("/complete");
        assertThat(sent.body().at("/result/variables")).isEmpty();
    }

    @Test
    void shouldAskAPerson_whenTheWorkIsDoneButItsResultIsUnusable() {
        assertThatThrownBy(() -> run("notJson", orchestrator.job(Map.of()))).isInstanceOf(OutcomeUnknownException.class).hasMessageContaining("the work is done");
    }

    @Test
    void shouldDenyTheUserTask_whenTheFunctionDoes() throws Exception {
        JsonNode result = sent("deny").body().at("/result/taskResult");

        assertThat(result.get("denied").asBoolean()).isTrue();
        assertThat(result.get("deniedReason").asString()).isEqualTo("too expensive");
    }

    @Test
    void shouldCorrectTheUserTask_whenTheFunctionDoes() throws Exception {
        JsonNode corrections = sent("correct").body().at("/result/taskResult/corrections");

        assertThat(corrections).isEqualTo(JsonMapper.shared().valueToTree(Map.of("assignee", "ann", "candidateGroups", List.of("sales"), "dueDate", "", "priority", 80)));
    }

    @Test
    void shouldChooseTheNextSteps_whenTheFunctionDoes() throws Exception {
        JsonNode body = sent("choose").body();

        assertThat(body.at("/result/variables/receipt").asString()).isEqualTo("r-1");
        assertThat(body.at("/result/adHocResult/cancelRemainingInstances").asBoolean()).isTrue();
        assertThat(body.at("/result/adHocResult/activateElements")).isEqualTo(JsonMapper.shared().valueToTree(
                List.of(Map.of("elementId", "call", "variables", Map.of("phone", "1")), Map.of("elementId", "mail", "variables", Map.of("to", "ann")))));
    }

    @Test
    void shouldThrowABusinessError_whenCamundasIsThrown() throws Exception {
        StubOrchestrator.Request sent = sent("businessError");

        assertThat(sent.path()).endsWith("/bpmn-error");
        assertThat(sent.body().toString()).contains("NO_MONEY", "the card is empty", "\"receipt\":\"none\"");
    }

    @Test
    void shouldFailWithRetriesAndPause_whenCamundasJobErrorIsThrown() throws Exception {
        StubOrchestrator.Request sent = sent("jobError");

        assertThat(sent.path()).endsWith("/fail");
        assertThat(sent.body().toString()).contains("try later", "\"retries\":5", "30000", "\"reason\":\"busy\"");
    }

    @Test
    void shouldComputeThePauseFromTheRetriesLeft() throws Exception {
        assertThat(sent("growingPause").body().toString()).as("3 retries, one of them used now").contains("2000");
    }

    @ParameterizedTest
    @ValueSource(strings = {"byHand", "byHandWithWholeClient"})
    void shouldCompleteTheJob_whenAMethodSendsCamundasCommand(String method) throws Exception {
        StubOrchestrator.Request sent = sentByHand(method);

        assertThat(sent.path()).endsWith("/complete");
        assertThat(sent.body().at("/result/variables")).isEqualTo(JsonMapper.shared().valueToTree(Map.of("receipt", "r-1", "charged", 150)));
    }

    @Test
    void shouldFailTheJob_whenAMethodSendsCamundasCommand() throws Exception {
        StubOrchestrator.Request sent = sentByHand("byHandFailing");

        assertThat(sent.path()).endsWith("/fail");
        assertThat(sent.body().toString()).contains("busy", "\"retries\":2", "30000", "\"reason\":\"night\"");
    }

    @Test
    void shouldThrowABusinessError_whenAMethodSendsCamundasCommand() throws Exception {
        StubOrchestrator.Request sent = sentByHand("byHandWithError");

        assertThat(sent.path()).endsWith("/bpmn-error");
        assertThat(sent.body().toString()).contains("NO_MONEY", "the card is empty", "\"left\":3");
    }

    @Test
    void shouldDecideAboutTheUserTask_whenAMethodSendsCamundasCommand() throws Exception {
        JsonNode result = sentByHand("byHandDenying").body().at("/result/taskResult");

        assertThat(result.get("denied").asBoolean()).isTrue();
        assertThat(result.get("deniedReason").asString()).isEqualTo("too expensive");
        assertThat(result.at("/corrections/priority").asInt()).isEqualTo(80);
    }

    @Test
    void shouldChooseTheNextSteps_whenAMethodSendsCamundasCommand() throws Exception {
        JsonNode result = sentByHand("byHandChoosing").body().get("result");

        assertThat(result.get("businessId").asString()).isEqualTo("order-8");
        assertThat(result.at("/adHocResult/cancelRemainingInstances").asBoolean()).isTrue();
        assertThat(result.at("/adHocResult/activateElements")).isEqualTo(JsonMapper.shared().valueToTree(List.of(Map.of("elementId", "call", "variables", Map.of("phone", "1")))));
    }

    @Test
    void shouldSendOnlyTheFirstAnswer_whenAMethodGivesTwo() throws Exception {
        assertThat(sentByHand("byHandTwice").path()).endsWith("/complete");

        CamundaFuture<?> second = (CamundaFuture<?>) workers.seen[0];
        assertThatThrownBy(second::join).isInstanceOf(ClientException.class).hasMessageContaining("has its answer already");
        assertThatThrownBy(() -> second.join(1, TimeUnit.SECONDS)).isInstanceOf(ClientException.class);
        assertThat(orchestrator.isIdle()).isTrue();
    }

    @Test
    void shouldNotAnswerOtherJobs() {
        assertThatIllegalArgumentException().isThrownBy(() -> byHand("anotherJob")).withMessageContaining("cannot answer the job 5");
        assertThatThrownBy(() -> byHand("takingJobs")).isInstanceOf(UnsupportedOperationException.class).hasMessageContaining("@ZeebeOrchWorker");
    }

    @Test
    void shouldReachCamundaThroughTheOrchestrator_whenAMethodTakesCamundasWholeClient() throws Exception {
        orchestrator.reply("{\"messageKey\": \"1\", \"tenantId\": \"acme\"}".getBytes(StandardCharsets.UTF_8));

        run("message", orchestrator.job(Map.of()));

        StubOrchestrator.Request first = orchestrator.next();
        assertThat(first.path()).isEqualTo("/v1/environments/default/camunda/v2/messages/publication");
        assertThat(first.authorization()).isEqualTo("Bearer secret");
        assertThat(first.body().get("tenantId").asString()).isEqualTo("acme");
        assertThat(orchestrator.next().body().get("correlationKey").asString()).as("closing it does nothing, because all jobs share it").isEqualTo("order-8");
    }

    @ParameterizedTest
    @ValueSource(strings = {"bill", "billInAMap"})
    void shouldUploadNewDocuments_whenAMethodReturnsThem(String method) throws Exception {
        orchestrator.reply(UPLOADED.getBytes(StandardCharsets.UTF_8));

        Answer answer = run(method, orchestrator.job(Map.of()));

        StubOrchestrator.Request upload = orchestrator.next();
        assertThat(upload.path()).startsWith("/v1/environments/default/camunda/v2/documents/batch");
        assertThat(upload.body().asString()).contains("bill.pdf", "%PDF");
        orchestrator.reply(new byte[0]);
        JsonNode variables = orchestrator.sent(answer).body().at("/result/variables");
        assertThat(variables.get("charged").asInt()).isEqualTo(150);
        assertThat(variables.at("/bill/0/camunda.document.type").asString()).isEqualTo("camunda");
        assertThat(variables.at("/bill/0/documentId").asString()).isEqualTo("d-1");
        assertThat(variables.at("/bill/0/metadata/fileName").asString()).isEqualTo("bill.pdf");
    }

    @Test
    void shouldAskAPerson_whenTheWorkIsDoneButItsDocumentsCannotBeUploaded() {
        orchestrator.reply(NOT_UPLOADED.getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> run("bill", orchestrator.job(Map.of()))).isInstanceOf(OutcomeUnknownException.class).hasRootCauseMessage("these documents could not be uploaded: [bill.pdf]");
    }

    @Test
    void shouldPassOnTheReferences_whenAMethodReturnsTheDocumentsItGot() throws Exception {
        JsonNode variables = orchestrator.sent(run("sameDocuments", orchestrator.job(Map.of("invoice", INVOICE)))).body().at("/result/variables");

        assertThat(variables.at("/invoice/0/documentId").asString()).isEqualTo("d 1");
        assertThat(variables.at("/invoice/0/metadata/customProperties/page").asInt()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"neverEnding", "lostResult"})
    void shouldRefuseTheMethodAtTheStart_whenItsJobsWouldNeverEndByHand(String method) {
        assertThatIllegalStateException().isThrownBy(() -> worker(workers, method, false)).withMessageContaining(method).withMessageContaining("autoComplete = false");
    }

    @Test
    void shouldPassOnOtherErrors() {
        assertThatThrownBy(() -> run("otherError", orchestrator.job(Map.of()))).isExactlyInstanceOf(IOException.class).hasMessage("disk full");
    }

    @Test
    void shouldPassOnAnError_soThatTheJobIsNotTakenForFailed() {
        assertThatThrownBy(() -> run("broken", orchestrator.job(Map.of()))).isExactlyInstanceOf(NoClassDefFoundError.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"unmarked", "list", "number", "maybe", "later", "upload"})
    void shouldRefuseTheMethodAtTheStart_whenItCannotWork(String method) {
        assertThatIllegalStateException().isThrownBy(() -> worker(workers, method)).withMessageContaining(method);
    }

    @Test
    void shouldCallTheMethodThroughTheProxy_whenTheBeanHasOne() throws Exception {
        ProxyFactory factory = new ProxyFactory(workers);
        factory.setProxyTargetClass(true);

        worker(factory.getProxy(), "ours").handle(orchestrator.job(ORDER));

        assertThat(workers.seen).startsWith(150, "Ann");
    }

    @Test
    void shouldSayWhatToDo_whenTheNameOfAParameterIsUnknown() throws Exception {
        MethodParameter withoutName = new MethodParameter(String.class.getMethod("concat", String.class), 0);
        MergedAnnotations annotations = MergedAnnotations.from(method("primitive").getParameters()[0]);

        assertThatIllegalStateException().isThrownBy(() -> AnnotatedArguments.name(withoutName, annotations.get(Variable.class))).withMessageContaining("-parameters");
        assertThatCode(() -> method("primitive")).doesNotThrowAnyException();
    }

    private StubOrchestrator.Request sent(String method) throws Exception {
        return orchestrator.sent(run(method, orchestrator.job(new HashMap<>())));
    }

    /** @return what the method itself sent. */
    private StubOrchestrator.Request sentByHand(String method) throws Exception {
        assertThat(byHand(method)).isSameAs(Answer.later());
        return orchestrator.next();
    }

    private Answer byHand(String method) throws Exception {
        return worker(workers, method, false).handle(orchestrator.job(Map.of()));
    }

    private Answer run(String method, Job job) throws Exception {
        return worker(workers, method).handle(job);
    }

    private WorkerMethod worker(Object bean, String name) {
        return worker(bean, name, true);
    }

    private WorkerMethod worker(Object bean, String name, boolean autoComplete) {
        Values values = new Values(JsonMapper.shared());
        Method method = method(name);
        return new WorkerMethod(bean, method, AopUtils.selectInvocableMethod(method, bean.getClass()), autoComplete, List.of(new CamundaClientSupport(values, gateway), new CamundaStarterSupport(values, gateway), new StandardSupport(values)));
    }

    private static Method method(String name) {
        return Stream.of(Workers.class.getDeclaredMethods()).filter(method -> method.getName().equals(name)).findFirst().orElseThrow(() -> new IllegalArgumentException(Arrays.toString(new String[]{name})));
    }
}
