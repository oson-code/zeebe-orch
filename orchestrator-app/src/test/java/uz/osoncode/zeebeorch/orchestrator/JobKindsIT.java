package uz.osoncode.zeebeorch.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.camunda.client.api.search.enums.ElementInstanceState;
import io.camunda.client.api.search.enums.UserTaskState;
import io.camunda.client.api.search.response.ElementInstance;
import io.camunda.client.api.search.response.UserTask;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.api.answer.AdHocResult;
import uz.osoncode.zeebeorch.api.answer.Completion;
import uz.osoncode.zeebeorch.api.answer.TaskCorrections;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.JobHandler;
import uz.osoncode.zeebeorch.client.JobWorker;
import uz.osoncode.zeebeorch.client.ZeebeOrch;
import uz.osoncode.zeebeorch.orchestrator.support.Api;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.transport.envelope.JobDetails;
import uz.osoncode.zeebeorch.transport.envelope.JobKind;
import uz.osoncode.zeebeorch.zeebe.support.Bpmn;

/** Every kind of job, from Camunda through the orchestrator to a worker and back. */
class JobKindsIT {

    private static final Duration SOON = Duration.ofSeconds(30);

    private static ZeebeOrch client;

    private final String name = MessageFormat.format("k{0}", UUID.randomUUID().toString().replace("-", "").substring(0, 12));

    @BeforeAll
    static void connect() {
        Orchestrator.start();
        client = ZeebeOrch.builder().url(Orchestrator.url()).token(Orchestrator.admin().createToken("WORKER")).name("kinds").broker("redis", Orchestrator.redisUri()).build();
    }

    @AfterAll
    static void disconnect() {
        client.close();
    }

    @Test
    void shouldAddVariables_whenAnExecutionListenerRuns() {
        deploy(Bpmn.serviceTask(name, MessageFormat.format("{0}-task", name), MessageFormat.format("<zeebe:executionListeners><zeebe:executionListener eventType=\"start\" type=\"{0}\"/></zeebe:executionListeners>", name)));
        List<Object> seen = new CopyOnWriteArrayList<>();
        try (JobWorker listener = open(name, job -> Answer.complete(Map.of("rate", 7))); JobWorker task = open(MessageFormat.format("{0}-task", name), job -> {
            seen.add(job.variable("rate", Integer.class));
            return Answer.complete();
        })) {
            long instance = start();

            await().atMost(SOON).untilAsserted(() -> assertThat(completedElements(instance)).contains("end"));
            assertThat(seen).containsExactly(7);
        }
    }

    @Test
    void shouldCorrectAndDeny_whenATaskListenerDecides() {
        deploy(Bpmn.userTask(name, name, "assigning", "completing"));
        Map<String, Answer> decisions = Map.of("ASSIGNING", Answer.correct(new TaskCorrections("ann", null, null, null, null, 80)), "COMPLETING", Answer.deny("not checked yet"));
        List<JobKind> kinds = new CopyOnWriteArrayList<>();
        try (JobWorker ignored = open(name, job -> {
            kinds.add(job.details().kind());
            return decisions.get(job.details().listenerEvent());
        })) {
            long instance = start();
            UserTask task = await().atMost(SOON).until(() -> userTask(instance), Objects::nonNull);

            Orchestrator.CAMUNDA.newAssignUserTaskCommand(task.getUserTaskKey()).assignee("bob").send().join();

            await().atMost(SOON).untilAsserted(() -> assertThat(userTask(instance)).isNotNull().extracting(UserTask::getAssignee, UserTask::getPriority).containsExactly("ann", 80));
            assertThatThrownBy(() -> Orchestrator.CAMUNDA.newCompleteUserTaskCommand(task.getUserTaskKey()).send().join()).hasMessageContaining("not checked yet");
            assertThat(kinds).containsOnly(JobKind.TASK_LISTENER);
            assertThat(completedElements(instance)).doesNotContain("review");
        }
    }

    @Test
    void shouldChooseTheNextSteps_whenAWorkerDrivesAnAdHocSubProcess() {
        String tool = MessageFormat.format("{0}-tool", name);
        deploy(Bpmn.adHoc(name, name, tool));
        List<Object> asked = new CopyOnWriteArrayList<>();
        AtomicInteger turns = new AtomicInteger();
        AdHocResult useTool = new AdHocResult(List.of(new AdHocResult.Activation("tool", Map.of("question", "how much?"))), false, false);
        AdHocResult finish = new AdHocResult(List.of(), true, false);
        try (JobWorker agent = open(name, job -> Answer.complete(new Completion(null, null, null, turns.incrementAndGet() == 1 ? useTool : finish))); JobWorker inner = open(tool, job -> {
            asked.add(job.variable("question", String.class));
            return Answer.complete();
        })) {
            long instance = start();

            await().atMost(SOON).untilAsserted(() -> assertThat(completedElements(instance)).contains("tool", "agent", "end"));
            assertThat(asked).containsExactly("how much?");
            assertThat(turns).hasValue(2);
        }
    }

    @Test
    void shouldRaiseAnIncident_whenTheAnswerDoesNotFitTheKindOfJob() {
        deploy(Bpmn.userTask(name, name, "creating"));
        try (JobWorker ignored = open(name, job -> Answer.complete(Map.of("listeners", "may not write variables")))) {
            long instance = start();

            await().atMost(SOON).untilAsserted(() -> assertThat(Orchestrator.CAMUNDA.newIncidentSearchRequest().filter(filter -> filter.processInstanceKey(instance)).send().join().items())
                    .singleElement().satisfies(incident -> assertThat(incident.getErrorMessage()).contains("variables")));
        }
    }

    @Test
    void shouldTellTheWorkerEverythingAboutTheJob() {
        deploy(Bpmn.serviceTask(name, name, "<zeebe:jobPriorityDefinition priority=\"42\"/>"));
        List<JobDetails> seen = new CopyOnWriteArrayList<>();
        try (JobWorker ignored = open(name, job -> {
            seen.add(job.details());
            return Answer.complete();
        })) {
            long instance = Orchestrator.CAMUNDA.newCreateInstanceCommand().bpmnProcessId(name).latestVersion().tags("vip").businessId("order-7").send().join().getProcessInstanceKey();

            await().atMost(SOON).untilAsserted(() -> assertThat(completedElements(instance)).contains("end"));
            assertThat(seen).singleElement().satisfies(details -> {
                assertThat(details.processInstanceKey()).isEqualTo(instance);
                assertThat(details.bpmnProcessId()).isEqualTo(name);
                assertThat(details.elementId()).isEqualTo("task");
                assertThat(details.priority()).isEqualTo(42);
                assertThat(details.tags()).containsExactly("vip");
                assertThat(details.businessId()).isEqualTo("order-7");
            });
        }
    }

    @Test
    void shouldRefuseAPersonsAnswer_whenItDoesNotFitTheKindOfJob() {
        Api admin = Orchestrator.admin();
        deploy(Bpmn.userTask(name, name, "creating"));
        try (JobWorker ignored = open(name, job -> {
            throw new NoClassDefFoundError("a/missing/Library");
        })) {
            start();
            JsonNode held = await().atMost(SOON).until(() -> admin.get(MessageFormat.format("/v1/dispatches?jobType={0}", name)).body().at("/content/0"), run -> "HELD".equals(run.path("state").asString()));
            String decision = MessageFormat.format("/v1/dispatches/{0}/decision", held.get("id").asString());

            assertThat(admin.post(decision, Map.of("decision", "COMPLETE", "variables", Map.of("x", 1), "reason", "test")).status()).isEqualTo(422);
            assertThat(admin.post(decision, Map.of("decision", "COMPLETE", "reason", "test")).status()).isEqualTo(204);
        }
    }

    private JobWorker open(String jobType, JobHandler handler) {
        return client.worker(jobType).handler(handler).open();
    }

    private void deploy(String model) {
        Orchestrator.CAMUNDA.newDeployResourceCommand().addResourceStringUtf8(model, MessageFormat.format("{0}.bpmn", name)).send().join();
    }

    private long start() {
        return Orchestrator.CAMUNDA.newCreateInstanceCommand().bpmnProcessId(name).latestVersion().send().join().getProcessInstanceKey();
    }

    private static List<String> completedElements(long instance) {
        return Orchestrator.CAMUNDA.newElementInstanceSearchRequest().filter(filter -> filter.processInstanceKey(instance).state(ElementInstanceState.COMPLETED)).send().join().items().stream()
                .map(ElementInstance::getElementId).toList();
    }

    private static UserTask userTask(long instance) {
        return Orchestrator.CAMUNDA.newUserTaskSearchRequest().filter(filter -> filter.processInstanceKey(instance).state(UserTaskState.CREATED)).send().join().items().stream().findFirst().orElse(null);
    }
}
