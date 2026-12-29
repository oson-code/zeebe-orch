package uz.osoncode.zeebeorch.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.text.MessageFormat;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.orchestrator.support.Api;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.orchestrator.support.Scenario;
import uz.osoncode.zeebeorch.orchestrator.support.TestWorker;
import uz.osoncode.zeebeorch.zeebe.support.CamundaServer;

/** The promise of this project, checked with a real Camunda: a job that charges a card charges it once. */
class NoAccidentalRerunIT {

    private static final Duration ZEEBE_TIMEOUT = Duration.ofSeconds(10);
    private static final Map<String, Object> SHORT_LIMITS = Map.of("zeebeTimeoutSeconds", ZEEBE_TIMEOUT.toSeconds(), "leaseTtlSeconds", 5, "reconnectGraceSeconds", 2);

    private static String token;

    private final AtomicInteger charges = new AtomicInteger();

    @BeforeAll
    static void start() {
        Orchestrator.start();
        token = Orchestrator.admin().createToken("WORKER");
    }

    @Test
    void shouldFinishTheProcess_whenAWorkerCompletesItsJob() throws Exception {
        Scenario scenario = new Scenario();
        try (TestWorker worker = new TestWorker(token, scenario.jobType(), scenario.jobType(), Map.of())) {
            long instance = scenario.start(Map.of("amount", 150));
            TestWorker.Job job = worker.next();

            assertThat(job.variable("amount")).isEqualTo(150);
            assertThat(job.envelope().headers()).containsEntry("region", "eu");
            assertThat(worker.claim(job).status()).isEqualTo(200);
            assertThat(worker.complete(job, Map.of("receipt", "r-1")).status()).isEqualTo(202);

            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("task", "end"));
            await().untilAsserted(() -> assertThat(scenario.state()).isEqualTo("COMPLETED"));
        }
    }

    @Test
    void shouldRetryAtOnce_andUseUpOneRetryPerFailure() throws Exception {
        int instances = 10;
        Scenario scenario = new Scenario();
        try (TestWorker worker = new TestWorker(token, scenario.jobType(), scenario.jobType(), Map.of())) {
            for (int i = 0; i < instances; i++) {
                scenario.start(Map.of());
            }
            Map<Long, List<Integer>> retries = new HashMap<>();
            for (int i = 0; i < instances * 3; i++) {
                TestWorker.Job job = worker.next(Duration.ofSeconds(5));
                assertThat(job).as("message %s of %s, so far %s", i, instances * 3, retries).isNotNull();
                retries.computeIfAbsent(job.envelope().jobKey(), key -> new ArrayList<>()).add(job.envelope().job().retries());
                worker.claim(job);
                assertThat(worker.call(job, "fail", Map.of("failure", Map.of("errorMessage", "broken on purpose"))).status()).isEqualTo(202);
            }

            assertThat(retries).hasSize(instances).allSatisfy((job, seen) -> assertThat(seen).containsExactly(3, 2, 1));
            assertThat(worker.next(Duration.ofMillis(500))).isNull();
        }
    }

    @Test
    void shouldCountDownFromTheNewRetries_whenAWorkerChangedThem() throws Exception {
        Scenario scenario = new Scenario();
        try (TestWorker worker = new TestWorker(token, scenario.jobType(), scenario.jobType(), Map.of())) {
            scenario.start(Map.of());
            TestWorker.Job job = worker.next();
            worker.claim(job);

            assertThat(worker.change(job, Map.of("retries", 9)).status()).isEqualTo(204);
            worker.call(job, "fail", Map.of("failure", Map.of("errorMessage", "broken on purpose")));

            assertThat(worker.next().envelope().job().retries()).isEqualTo(8);
        }
    }

    @Test
    void shouldRunOnce_whenAJobTakesLongerThanZeebesTimeout() throws Exception {
        Scenario scenario = new Scenario();
        try (TestWorker first = new TestWorker(token, name(scenario, 1), scenario.jobType(), Map.of()); TestWorker second = new TestWorker(token, name(scenario, 2), scenario.jobType(), Map.of())) {
            scenario.configure(SHORT_LIMITS);
            long instance = scenario.start(Map.of());
            TestWorker owner = first;
            TestWorker.Job job = first.next(Duration.ofSeconds(10));
            if (job == null) {
                owner = second;
                job = second.next();
            }

            charge(owner, job, ZEEBE_TIMEOUT.multipliedBy(3));

            assertThat(owner.complete(job, Map.of()).status()).isEqualTo(202);
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("end"));
            assertThat(first.next(Duration.ofMillis(200))).isNull();
            assertThat(second.next(Duration.ofMillis(200))).isNull();
            assertThat(scenario.runs()).hasSize(1);
            assertThat(charges).hasValue(1);
        }
    }

    @Test
    void shouldLetOnlyOneStart_whenTwoWorkersGetTheSameMessage() throws Exception {
        Scenario scenario = new Scenario();
        try (TestWorker worker = new TestWorker(token, name(scenario, 1), scenario.jobType(), Map.of())) {
            scenario.start(Map.of());
            TestWorker.Job job = worker.next();
            TestWorker.Job copy = new TestWorker.Job(job.envelope(), "second-delivery");

            assertThat(worker.claim(job).status()).isEqualTo(200);
            Api.Answer refused = worker.claim(copy);

            assertThat(refused.status()).isEqualTo(409);
            assertThat(refused.code()).isEqualTo("ALREADY_CLAIMED");
            assertThat(worker.complete(copy, Map.of()).code()).isEqualTo("STALE_LEASE");
            assertThat(worker.complete(job, Map.of()).status()).isEqualTo(202);
            assertThat(worker.complete(job, Map.of()).body().get("repeated").asBoolean()).isTrue();
            assertThat(worker.complete(job, Map.of("other", 1)).code()).isEqualTo("ALREADY_SETTLED");
        }
    }

    @Test
    void shouldHoldTheJobForAPerson_whenTheWorkerDiesAfterStarting() throws Exception {
        Scenario scenario = new Scenario();
        try (TestWorker worker = new TestWorker(token, name(scenario, 1), scenario.jobType(), Map.of())) {
            scenario.configure(SHORT_LIMITS);
            long instance = scenario.start(Map.of());
            TestWorker.Job job = worker.next();
            assertThat(worker.claim(job).status()).isEqualTo(200);
            charges.incrementAndGet();

            await().atMost(Duration.ofSeconds(25)).untilAsserted(() -> assertThat(scenario.state()).isEqualTo("HELD"));
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(Orchestrator.CAMUNDA.newIncidentSearchRequest().filter(filter -> filter.processInstanceKey(instance)).send().join().items()).hasSize(1));
            assertThat(worker.complete(job, Map.of("receipt", "late")).code()).isEqualTo("STALE_LEASE");

            Api admin = Orchestrator.admin();
            String path = MessageFormat.format("/v1/dispatches/{0}", job.envelope().dispatchId());
            assertThat(admin.get(path).body().at("/answers/lateAnswer/payload/variables/receipt").asString()).isEqualTo("late");
            assertThat(admin.post(MessageFormat.format("{0}/decision", path), Map.of("decision", "COMPLETE", "variables", Map.of("receipt", "late"), "reason", "seen at the bank")).status()).isEqualTo(204);

            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("task", "end"));
            assertThat(worker.next(Duration.ofMillis(200))).isNull();
            assertThat(charges).hasValue(1);
        }
    }

    @Test
    void shouldChargeOnce_whenASafeJobIsRunAgain() throws Exception {
        Scenario scenario = new Scenario();
        try (TestWorker worker = new TestWorker(token, name(scenario, 1), scenario.jobType(), Map.of())) {
            Map<String, Object> settings = new HashMap<>(SHORT_LIMITS);
            settings.put("rerunPolicy", "RERUN");
            scenario.configure(settings);
            long instance = scenario.start(Map.of());

            TestWorker.Job lost = worker.next();
            worker.claim(lost);
            chargeOnce(worker, lost);
            TestWorker.Job again = worker.next();
            worker.claim(again);
            chargeOnce(worker, again);

            assertThat(again.envelope().attempt()).isEqualTo(2);
            assertThat(again.envelope().fencingEpoch()).isGreaterThan(lost.envelope().fencingEpoch());
            assertThat(again.envelope().idempotencyKey()).isEqualTo(lost.envelope().idempotencyKey());
            assertThat(worker.complete(again, Map.of()).status()).isEqualTo(202);
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("end"));
            assertThat(charges).hasValue(1);
        }
    }

    @Test
    void shouldRunOnce_whenTheOrchestratorIsDownLongerThanZeebesTimeout() throws Exception {
        Scenario scenario = new Scenario();
        try (TestWorker worker = new TestWorker(token, name(scenario, 1), scenario.jobType(), Map.of())) {
            scenario.configure(SHORT_LIMITS);
            long instance = scenario.start(Map.of());
            TestWorker.Job job = worker.next();
            worker.claim(job);
            charges.incrementAndGet();

            Orchestrator.stop();
            Thread.sleep(ZEEBE_TIMEOUT.plusSeconds(5));
            Orchestrator.start();

            assertThat(worker.claim(job).status()).isEqualTo(200);
            assertThat(worker.complete(job, Map.of()).status()).isEqualTo(202);
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("end"));
            assertThat(worker.next(Duration.ofMillis(200))).isNull();
            assertThat(charges).hasValue(1);
        }
    }

    /** Zeebe takes the answer only after it has offered the job again, so someone has to ask for it even without workers. */
    @Test
    void shouldDeliverTheAnswer_whenTheOnlyWorkerIsLeaving() throws Exception {
        Scenario scenario = new Scenario();
        try (TestWorker worker = new TestWorker(token, name(scenario, 1), scenario.jobType(), Map.of())) {
            scenario.configure(SHORT_LIMITS);
            long instance = scenario.start(Map.of());
            TestWorker.Job job = worker.next();
            worker.claim(job);
            assertThat(Orchestrator.admin().post(MessageFormat.format("/v1/workers/{0}/drain", name(scenario, 1)), Map.of()).status()).isLessThan(300);

            Orchestrator.stop();
            Thread.sleep(ZEEBE_TIMEOUT.plusSeconds(2));
            Orchestrator.start();

            assertThat(worker.complete(job, Map.of()).status()).isEqualTo(202);
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("end"));
            assertThat(scenario.runs()).hasSize(1);
        }
    }

    @Test
    void shouldAskAPerson_whenAValueCannotBeStored() throws Exception {
        Scenario scenario = new Scenario();
        try (TestWorker worker = new TestWorker(token, name(scenario, 1), scenario.jobType(), Map.of())) {
            long broken = scenario.start(Map.of("text", "a\u0000b"));
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(Orchestrator.CAMUNDA.newIncidentSearchRequest().filter(filter -> filter.processInstanceKey(broken)).send().join().items())
                    .singleElement().satisfies(incident -> assertThat(incident.getErrorMessage()).contains("cannot store")));

            long instance = scenario.start(Map.of());
            TestWorker.Job job = worker.next();
            worker.claim(job);
            Api.Answer refused = worker.complete(job, Map.of("text", "a\u0000b"));
            assertThat(refused.status()).isEqualTo(400);
            assertThat(worker.complete(job, Map.of("text", "ab")).status()).isEqualTo(202);
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("end"));
        }
    }

    @Test
    void shouldRunEachJobOnce_whenCamundaCrashesMeanwhile() throws Exception {
        Scenario scenario = new Scenario();
        try (TestWorker worker = new TestWorker(token, scenario.jobType(), scenario.jobType(), Map.of())) {
            scenario.configure(SHORT_LIMITS);
            List<Long> instances = List.of(scenario.start(Map.of()), scenario.start(Map.of()), scenario.start(Map.of()));
            TestWorker.Job running = worker.next();
            TestWorker.Job finishing = worker.next();
            TestWorker.Job waiting = worker.next();
            worker.claim(running);
            worker.claim(finishing);

            CamundaServer.kill();
            assertThat(worker.complete(finishing, Map.of()).status()).isEqualTo(202);
            try (ExecutorService starter = Executors.newSingleThreadExecutor()) {
                Future<?> camunda = starter.submit(CamundaServer::startAgain);
                while (!camunda.isDone()) {
                    assertThat(worker.claim(running).status()).isEqualTo(200);
                    worker.heartbeat();
                    Thread.sleep(1500);
                }
                camunda.get();
            }

            assertThat(worker.claim(waiting).status()).isEqualTo(200);
            assertThat(worker.complete(waiting, Map.of()).status()).isEqualTo(202);
            assertThat(worker.complete(running, Map.of()).status()).isEqualTo(202);
            await().atMost(Duration.ofSeconds(60)).ignoreExceptions().untilAsserted(() -> assertThat(instances).allSatisfy(instance -> assertThat(scenario.completedElements(instance)).contains("end")));
            assertThat(worker.next(ZEEBE_TIMEOUT)).as("a job sent a second time").isNull();
        }
    }

    /** Works on a job for a while and sends heartbeats, as a real worker does. */
    private void charge(TestWorker worker, TestWorker.Job job, Duration time) throws InterruptedException {
        Instant end = Instant.now().plus(time);
        charges.incrementAndGet();
        while (Instant.now().isBefore(end)) {
            assertThat(worker.claim(job).status()).isEqualTo(200);
            worker.heartbeat();
            Thread.sleep(1500);
        }
    }

    private void chargeOnce(TestWorker worker, TestWorker.Job job) {
        Api.Answer begin = worker.call(job, "effects/charge/begin", Map.of("beginToken", UUID.randomUUID().toString()));
        if (begin.body().get("status").asString().equals("PROCEED")) {
            charges.incrementAndGet();
            assertThat(worker.call(job, "effects/charge/finish", Map.of("result", Map.of("receipt", "r-1"))).status()).isEqualTo(204);
        } else {
            assertThat(begin.body().at("/result/receipt").asString()).isEqualTo("r-1");
        }
    }

    private static String name(Scenario scenario, int number) {
        return MessageFormat.format("{0}-{1}", scenario.jobType(), number);
    }
}
