package uz.osoncode.zeebeorch.zeebe.job;

import static org.assertj.core.api.Assertions.assertThat;

import io.camunda.client.CamundaClient;
import io.camunda.client.api.search.enums.ElementInstanceState;
import io.camunda.client.api.search.enums.ProcessInstanceState;
import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.api.answer.AdHocResult;
import uz.osoncode.zeebeorch.api.answer.BusinessError;
import uz.osoncode.zeebeorch.api.answer.Completion;
import uz.osoncode.zeebeorch.api.answer.Failure;
import uz.osoncode.zeebeorch.api.answer.TaskCorrections;
import uz.osoncode.zeebeorch.api.answer.TaskListenerResult;
import uz.osoncode.zeebeorch.ledger.enums.SettleKind;
import uz.osoncode.zeebeorch.ledger.enums.SettleOutcome;
import uz.osoncode.zeebeorch.ledger.model.LockRenewal;
import uz.osoncode.zeebeorch.ledger.model.OfferedJob;
import uz.osoncode.zeebeorch.ledger.model.SettleTask;
import uz.osoncode.zeebeorch.transport.envelope.JobKind;
import uz.osoncode.zeebeorch.zeebe.support.Bpmn;
import uz.osoncode.zeebeorch.zeebe.support.CamundaServer;

/** Every job command and every kind of job against a real Camunda 8.10, over gRPC and over REST. */
@Execution(ExecutionMode.CONCURRENT)
class ZeebeJobsIT {

    private static final Duration LOCK = Duration.ofMinutes(5);
    private static CamundaClient camunda;

    @BeforeAll
    static void connect() {
        camunda = CamundaServer.client();
    }

    @AfterAll
    static void disconnect() {
        camunda.close();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldDescribeAndCompleteAServiceTask(boolean rest) {
        Scene scene = new Scene(rest);
        long instance = scene.start(Bpmn.serviceTask(scene.id, scene.type, "<zeebe:jobPriorityDefinition priority=\"7\"/>"));

        OfferedJob job = scene.next(LOCK);

        assertThat(job.details().kind()).isEqualTo(JobKind.BPMN_ELEMENT);
        assertThat(job.details().processInstanceKey()).isEqualTo(instance);
        // Zeebe's gRPC protocol has no field for it
        assertThat(job.details().rootProcessInstanceKey()).isEqualTo(rest ? instance : null);
        assertThat(job.details().elementId()).isEqualTo("task");
        assertThat(job.details().retries()).isEqualTo(3);
        assertThat(job.details().priority()).isEqualTo(7);
        assertThat(job.details().tags()).containsExactly("vip");
        assertThat(job.headers()).containsEntry("region", "eu");
        assertThat(job.variables()).containsEntry("amount", 150).containsEntry("big", 9007199254740993L);
        assertThat(job.nativeLeaseToken()).isNotBlank();

        assertThat(scene.answer(job, SettleKind.COMPLETE, new Completion(Map.of("paid", true), "order-1", null, null)).outcome()).isEqualTo(SettleOutcome.ACCEPTED);

        await(() -> scene.state(instance) == ProcessInstanceState.COMPLETED);
        assertThat(scene.variable(instance, "paid")).isEqualTo("true");
        assertThat(camunda.newProcessInstanceGetRequest(instance).send().join().getBusinessId()).isEqualTo("order-1");
        assertThat(scene.answer(job, SettleKind.COMPLETE, Completion.of(Map.of())).outcome()).isEqualTo(SettleOutcome.JOB_GONE);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldRefuseTheOldLease_afterZeebeOfferedTheJobAgain(boolean rest) {
        Scene scene = new Scene(rest);
        scene.start(Bpmn.serviceTask(scene.id, scene.type, ""));
        OfferedJob first = scene.next(Duration.ofSeconds(1));
        OfferedJob second = scene.next(LOCK);

        assertThat(second.ref()).isEqualTo(first.ref());
        assertThat(second.nativeLeaseToken()).isNotEqualTo(first.nativeLeaseToken());
        assertThat(scene.answer(first, SettleKind.COMPLETE, Completion.of(Map.of())).outcome()).isEqualTo(SettleOutcome.NOT_ACTIVATED);
        assertThat(scene.answer(second, SettleKind.COMPLETE, Completion.of(Map.of())).outcome()).isEqualTo(SettleOutcome.ACCEPTED);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldKeepTheJob_whileItsLockIsRenewed(boolean rest) throws Exception {
        Scene scene = new Scene(rest);
        scene.start(Bpmn.serviceTask(scene.id, scene.type, ""));
        OfferedJob job = scene.next(Duration.ofSeconds(3));

        assertThat(scene.jobs.renewLock(new LockRenewal(UUID.randomUUID(), job.ref(), job.nativeLeaseToken(), LOCK)).outcome()).isEqualTo(SettleOutcome.ACCEPTED);
        Thread.sleep(3500);

        assertThat(scene.jobs.poll(scene.key(), scene.spec(LOCK), 1)).isEmpty();
        assertThat(scene.answer(job, SettleKind.COMPLETE, Completion.of(Map.of())).outcome()).isEqualTo(SettleOutcome.ACCEPTED);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldNotKeepALaterOfferAlive_withTheOldLease(boolean rest) {
        Scene scene = new Scene(rest);
        scene.start(Bpmn.serviceTask(scene.id, scene.type, ""));
        OfferedJob first = scene.next(Duration.ofSeconds(1));
        OfferedJob second = scene.next(LOCK);

        assertThat(renew(scene, first)).isEqualTo(SettleOutcome.NOT_ACTIVATED);
        assertThat(renew(scene, second)).isEqualTo(SettleOutcome.ACCEPTED);
    }

    private static SettleOutcome renew(Scene scene, OfferedJob job) {
        return scene.jobs.renewLock(new LockRenewal(UUID.randomUUID(), job.ref(), job.nativeLeaseToken(), LOCK)).outcome();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldHandBackWithoutUsingARetry_andFailWithOne(boolean rest) {
        Scene scene = new Scene(rest);
        scene.start(Bpmn.serviceTask(scene.id, scene.type, ""));

        scene.answer(scene.next(LOCK), SettleKind.HAND_BACK, null);
        OfferedJob again = scene.next(LOCK);
        assertThat(again.details().retries()).isEqualTo(3);

        assertThat(scene.answer(again, SettleKind.FAIL, new Failure(null, 100L, "card service down", Map.of("lastError", "503"))).outcome()).isEqualTo(SettleOutcome.ACCEPTED);
        OfferedJob retried = scene.next(LOCK);
        assertThat(retried.details().retries()).isEqualTo(2);
        assertThat(retried.variables()).containsEntry("lastError", "503");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldRaiseAnIncident_andReopenTheJob(boolean rest) {
        Scene scene = new Scene(rest);
        long instance = scene.start(Bpmn.serviceTask(scene.id, scene.type, ""));
        OfferedJob job = scene.next(LOCK);

        assertThat(scene.settle(job, SettleKind.RAISE_INCIDENT, Map.of("errorMessage", "the worker stopped responding")).outcome()).isEqualTo(SettleOutcome.ACCEPTED);
        await(() -> !camunda.newIncidentSearchRequest().filter(f -> f.processInstanceKey(instance)).send().join().items().isEmpty());
        assertThat(camunda.newIncidentSearchRequest().filter(f -> f.processInstanceKey(instance)).send().join().items().getFirst().getErrorMessage()).isEqualTo("the worker stopped responding");
        assertThat(scene.answer(job, SettleKind.COMPLETE, Completion.of(Map.of())).outcome()).isEqualTo(SettleOutcome.NOT_ACTIVATED);

        await(() -> scene.settle(job, SettleKind.REOPEN, Map.of()).outcome() == SettleOutcome.ACCEPTED);
        assertThat(scene.next(LOCK).ref()).isEqualTo(job.ref());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldRecogniseItsOwnIncident_whenTheReplyGotLost(boolean rest) {
        Scene scene = new Scene(rest);
        long instance = scene.start(Bpmn.serviceTask(scene.id, scene.type, ""));
        OfferedJob job = scene.next(LOCK);
        Failure last = new Failure(0, null, "no retries left", null);

        assertThat(scene.answer(job, SettleKind.FAIL, last).outcome()).isEqualTo(SettleOutcome.ACCEPTED);

        await(() -> scene.answer(job, SettleKind.FAIL, last).outcome() == SettleOutcome.ACCEPTED);
        assertThat(scene.settle(job, SettleKind.RAISE_INCIDENT, Map.of("errorMessage", "again")).outcome()).isEqualTo(SettleOutcome.ACCEPTED);
        assertThat(camunda.newIncidentSearchRequest().filter(f -> f.processInstanceKey(instance)).send().join().items()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldKeepTrying_whenThereIsNoIncidentToResolve(boolean rest) {
        Scene scene = new Scene(rest);
        scene.start(Bpmn.serviceTask(scene.id, scene.type, ""));
        OfferedJob job = scene.next(LOCK);

        assertThat(scene.settle(job, SettleKind.REOPEN, Map.of()).outcome()).as("the job is still there").isEqualTo(SettleOutcome.UNAVAILABLE);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldThrowABpmnError_caughtByItsBoundaryEvent(boolean rest) {
        Scene scene = new Scene(rest);
        long instance = scene.start(Bpmn.serviceTask(scene.id, scene.type, ""));

        assertThat(scene.answer(scene.next(LOCK), SettleKind.THROW_ERROR, new BusinessError("BIZ", "no money", Map.of())).outcome()).isEqualTo(SettleOutcome.ACCEPTED);

        await(() -> scene.state(instance) == ProcessInstanceState.COMPLETED);
        assertThat(scene.elements(instance)).contains("end-error").doesNotContain("end");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldReportTheJobGone_whenItsProcessWasCancelled(boolean rest) {
        Scene scene = new Scene(rest);
        long instance = scene.start(Bpmn.serviceTask(scene.id, scene.type, ""));
        OfferedJob job = scene.next(LOCK);
        camunda.newCancelInstanceCommand(instance).send().join();

        assertThat(scene.jobs.renewLock(new LockRenewal(UUID.randomUUID(), job.ref(), job.nativeLeaseToken(), LOCK)).outcome()).isEqualTo(SettleOutcome.JOB_GONE);
        assertThat(scene.answer(job, SettleKind.COMPLETE, Completion.of(Map.of())).outcome()).isEqualTo(SettleOutcome.JOB_GONE);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldChangeRetriesPriorityAndTimeout_onlyWithTheCurrentLease(boolean rest) {
        Scene scene = new Scene(rest);
        scene.start(Bpmn.serviceTask(scene.id, scene.type, ""));
        OfferedJob job = scene.next(LOCK);

        assertThat(scene.jobs.change(job.ref().jobKey(), "guess", 9, null, null).outcome()).isEqualTo(SettleOutcome.NOT_ACTIVATED);
        assertThat(scene.jobs.change(job.ref().jobKey(), job.nativeLeaseToken(), 9, 42, 200L).outcome()).isEqualTo(SettleOutcome.ACCEPTED);

        OfferedJob again = scene.next(LOCK);
        assertThat(again.details().retries()).isEqualTo(9);
        assertThat(again.details().priority()).isEqualTo(42);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldRunAnExecutionListener_thatAddsVariables(boolean rest) {
        Scene scene = new Scene(rest);
        scene.start(Bpmn.serviceTask(scene.id, "unused-" + scene.type,
                "<zeebe:executionListeners><zeebe:executionListener eventType=\"start\" type=\"" + scene.type + "\" retries=\"3\"/></zeebe:executionListeners>"));

        OfferedJob job = scene.next(LOCK);

        assertThat(job.details().kind()).isEqualTo(JobKind.EXECUTION_LISTENER);
        assertThat(job.details().listenerEvent()).isEqualTo("START");
        assertThat(scene.answer(job, SettleKind.COMPLETE, Completion.of(Map.of("prepared", true))).outcome()).isEqualTo(SettleOutcome.ACCEPTED);
        assertThat(scene.next("unused-" + scene.type, LOCK).variables()).containsEntry("prepared", true);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldLetATaskListenerCorrectAndDeny(boolean rest) {
        Scene scene = new Scene(rest);
        long instance = scene.start(Bpmn.userTask(scene.id, scene.type, "creating", "completing"));

        OfferedJob creating = scene.next(LOCK);
        assertThat(creating.details().kind()).isEqualTo(JobKind.TASK_LISTENER);
        assertThat(creating.details().listenerEvent()).isEqualTo("CREATING");
        assertThat(creating.details().userTask()).containsKey("userTaskKey");
        TaskCorrections corrections = new TaskCorrections("anna", "2030-01-02T03:04:05Z", null, List.of("anna", "bob"), null, 80);
        assertThat(scene.answer(creating, SettleKind.COMPLETE, new Completion(null, null, new TaskListenerResult(false, null, corrections), null)).outcome()).isEqualTo(SettleOutcome.ACCEPTED);

        long task = Long.parseLong(creating.details().userTask().get("userTaskKey").toString());
        await(() -> camunda.newUserTaskSearchRequest().filter(f -> f.processInstanceKey(instance)).send().join().items().stream().anyMatch(found -> "anna".equals(found.getAssignee())));
        var corrected = camunda.newUserTaskGetRequest(task).send().join();
        assertThat(corrected.getPriority()).isEqualTo(80);
        assertThat(corrected.getCandidateUsers()).containsExactly("anna", "bob");
        assertThat(corrected.getDueDate()).isEqualTo("2030-01-02T03:04:05Z");

        var completing = camunda.newCompleteUserTaskCommand(task).send();
        OfferedJob denied = scene.next(LOCK);
        assertThat(denied.details().listenerEvent()).isEqualTo("COMPLETING");
        assertThat(scene.answer(denied, SettleKind.COMPLETE, new Completion(null, null, new TaskListenerResult(true, "attach the invoice", null), null)).outcome()).isEqualTo(SettleOutcome.ACCEPTED);
        assertThat(completing.toCompletableFuture()).failsWithin(Duration.ofSeconds(10)).withThrowableThat().withMessageContaining("attach the invoice");
        assertThat(scene.state(instance)).isEqualTo(ProcessInstanceState.ACTIVE);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldDriveAnAdHocSubProcess(boolean rest) {
        Scene scene = new Scene(rest);
        long instance = scene.start(Bpmn.adHoc(scene.id, scene.type, "inner-" + scene.type));
        OfferedJob agent = scene.next(LOCK);
        assertThat(agent.details().kind()).isEqualTo(JobKind.AD_HOC_SUB_PROCESS);

        AdHocResult next = new AdHocResult(List.of(new AdHocResult.Activation("tool", Map.of("query", "balance"))), false, false);
        assertThat(scene.answer(agent, SettleKind.COMPLETE, new Completion(null, null, null, next)).outcome()).isEqualTo(SettleOutcome.ACCEPTED);
        OfferedJob tool = scene.next("inner-" + scene.type, LOCK);
        assertThat(tool.variables()).containsEntry("query", "balance");
        scene.answer(tool, SettleKind.COMPLETE, Completion.of(Map.of()));

        OfferedJob done = scene.next(LOCK);
        scene.answer(done, SettleKind.COMPLETE, new Completion(Map.of("answer", 42), null, null, new AdHocResult(List.of(), true, true)));
        await(() -> scene.state(instance) == ProcessInstanceState.COMPLETED);
        assertThat(scene.elements(instance)).contains("tool", "end");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldLetAnAdHocSubProcessEndInABpmnError(boolean rest) {
        Scene scene = new Scene(rest);
        long instance = scene.start(Bpmn.adHoc(scene.id, scene.type, "inner-" + scene.type));

        assertThat(scene.answer(scene.next(LOCK), SettleKind.THROW_ERROR, new BusinessError("BIZ", null, null)).outcome()).isEqualTo(SettleOutcome.ACCEPTED);

        await(() -> scene.elements(instance).contains("end-error"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldReceivePushedJobs_withLeases(boolean rest) throws Exception {
        Scene scene = new Scene(rest);
        scene.deploy(Bpmn.serviceTask(scene.id, scene.type, ""));
        Queue<OfferedJob> pushed = new ConcurrentLinkedQueue<>();
        AtomicBoolean ended = new AtomicBoolean();
        AutoCloseable stream = scene.jobs.stream(scene.key(), scene.spec(LOCK), pushed::add, () -> ended.set(true));
        // the broker learns about a new stream shortly after it opens
        Thread.sleep(1000);

        scene.start();
        await(() -> pushed.size() == 1);
        assertThat(pushed.peek().nativeLeaseToken()).isNotBlank();
        assertThat(scene.answer(pushed.peek(), SettleKind.COMPLETE, Completion.of(Map.of())).outcome()).isEqualTo(SettleOutcome.ACCEPTED);

        stream.close();
        await(ended::get);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldPointOutDocuments(boolean rest) {
        Scene scene = new Scene(rest);
        scene.deploy(Bpmn.serviceTask(scene.id, scene.type, ""));
        var document = camunda.newCreateDocumentCommand().content(new ByteArrayInputStream("invoice".getBytes())).fileName("invoice.txt").send().join();
        camunda.newCreateInstanceCommand().bpmnProcessId(scene.id).latestVersion().variables(Map.of("files", List.of(document), "amount", 1)).send().join();

        assertThat(scene.next(LOCK).details().documents()).singleElement().satisfies(found -> assertThat(found).containsEntry("documentId", document.getDocumentId()));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldServeHigherPriorityFirst(boolean rest) {
        Scene scene = new Scene(rest);
        scene.deploy(Bpmn.serviceTask(scene.id, scene.type, "<zeebe:jobPriorityDefinition priority=\"=p\"/>"));
        for (int priority : new int[] {1, 9, 5}) {
            camunda.newCreateInstanceCommand().bpmnProcessId(scene.id).latestVersion().variables(Map.of("p", priority)).send().join();
        }

        assertThat(List.of(scene.next(LOCK), scene.next(LOCK), scene.next(LOCK))).extracting(job -> job.details().priority()).containsExactly(9, 5, 1);
    }

    /** One process with its own name and job type, so tests can run side by side. */
    private static final class Scene {

        private final String id = "p" + UUID.randomUUID().toString().replace("-", "");
        private final String type = "work-" + id;
        private final CamundaClient client;
        private final ZeebeJobs jobs;

        private Scene(boolean rest) {
            var environment = CamundaServer.environment("test", rest);
            client = uz.osoncode.zeebeorch.zeebe.connection.CamundaClients.create(environment);
            jobs = new ZeebeJobs(environment, client);
        }

        private void deploy(String bpmn) {
            camunda.newDeployResourceCommand().addResourceStringUtf8(bpmn, id + ".bpmn").send().join();
        }

        private long start(String bpmn) {
            deploy(bpmn);
            return start();
        }

        private long start() {
            return camunda.newCreateInstanceCommand().bpmnProcessId(id).latestVersion().variables(Map.of("amount", 150, "big", 9007199254740993L)).tags("vip").send().join().getProcessInstanceKey();
        }

        private PollKey key() {
            return new PollKey("test", "<default>", type);
        }

        private PollSpec spec(Duration lock) {
            return new PollSpec(lock, List.of(), false);
        }

        private OfferedJob next(Duration lock) {
            return next(type, lock);
        }

        private OfferedJob next(String jobType, Duration lock) {
            for (int attempt = 0; attempt < 3; attempt++) {
                List<OfferedJob> found = jobs.poll(new PollKey("test", "<default>", jobType), spec(lock), 1);
                if (!found.isEmpty()) {
                    return found.getFirst();
                }
            }
            throw new AssertionError("no job arrived");
        }

        @SuppressWarnings("unchecked")
        private SettleReply answer(OfferedJob job, SettleKind kind, Object payload) {
            return settle(job, kind, payload == null ? Map.of() : JsonMapper.shared().convertValue(payload, Map.class));
        }

        private SettleReply settle(OfferedJob job, SettleKind kind, Map<String, Object> payload) {
            return jobs.settle(new SettleTask(UUID.randomUUID(), UUID.randomUUID(), job.ref(), job.tenantId(), job.jobType(), Duration.ZERO, kind, payload, job.nativeLeaseToken(), job.details().retries(), 1, null));
        }

        private ProcessInstanceState state(long instance) {
            return camunda.newProcessInstanceSearchRequest().filter(f -> f.processInstanceKey(instance)).send().join().items().stream().findFirst().map(found -> found.getState()).orElse(null);
        }

        private List<String> elements(long instance) {
            return camunda.newElementInstanceSearchRequest().filter(f -> f.processInstanceKey(instance).state(ElementInstanceState.COMPLETED)).send().join().items().stream().map(found -> found.getElementId()).toList();
        }

        private String variable(long instance, String name) {
            return camunda.newVariableSearchRequest().filter(f -> f.processInstanceKey(instance).name(name)).send().join().items().getFirst().getValue();
        }
    }

    private static void await(BooleanSupplier condition) {
        long end = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("gave up waiting").isLessThan(end);
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
