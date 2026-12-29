package uz.osoncode.zeebeorch.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.BpmnError;
import uz.osoncode.zeebeorch.client.Job;
import uz.osoncode.zeebeorch.client.JobHandler;
import uz.osoncode.zeebeorch.client.JobWorker;
import uz.osoncode.zeebeorch.client.OutcomeUnknownException;
import uz.osoncode.zeebeorch.client.RefusedException;
import uz.osoncode.zeebeorch.client.WorkerState;
import uz.osoncode.zeebeorch.client.ZeebeOrch;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.orchestrator.support.Scenario;
import uz.osoncode.zeebeorch.orchestrator.support.TestWorker;

/** The Java client against a real orchestrator and a real Camunda. */
class JavaClientIT {

    private static final Map<String, Object> SHORT_LIMITS = Map.of("zeebeTimeoutSeconds", 10, "leaseTtlSeconds", 5, "reconnectGraceSeconds", 2);
    private static final Duration SOON = Duration.ofSeconds(30);

    private static ZeebeOrch client;

    private final Scenario scenario = new Scenario();
    private final AtomicInteger charges = new AtomicInteger();

    @BeforeAll
    static void connect() {
        Orchestrator.start();
        Map<String, Object> token = Map.of("name", "java", "grants", List.of(Map.of("role", "WORKER"), Map.of("role", "OPERATOR", "environment", "default")));
        client = client(Orchestrator.admin().post("/v1/tokens", token).body().get("token").asString());
    }

    @AfterAll
    static void disconnect() {
        client.close();
    }

    record Order(int amount, String customer) {
    }

    @Test
    void shouldFinishTheProcess_whenAHandlerAnswers() {
        List<Object> seen = new CopyOnWriteArrayList<>();
        try (JobWorker ignored = worker(job -> {
            seen.addAll(List.of(job.variables(Order.class), job.headers().get("region"), job.attempt(), job.details().retries()));
            return Answer.complete(Map.of("receipt", "r-1"));
        })) {
            long instance = scenario.start(Map.of("amount", 150, "customer", "Ann", "more", true));

            assertFinished(instance);
            assertThat(seen).containsExactly(new Order(150, "Ann"), "eu", 1, 3);
        }
    }

    @Test
    void shouldRunOnce_whenAHandlerIsSlowerThanZeebesTimeout() {
        try (JobWorker ignored = worker(job -> {
            charges.incrementAndGet();
            Thread.sleep(25_000);
            return Answer.complete();
        }); JobWorker other = worker(job -> {
            charges.incrementAndGet();
            Thread.sleep(25_000);
            return Answer.complete();
        })) {
            scenario.configure(SHORT_LIMITS);
            long instance = scenario.start(Map.of());

            assertFinished(instance);
            assertThat(charges).hasValue(1);
            assertThat(scenario.runs()).hasSize(1);
        }
    }

    @Test
    void shouldDeliverTheAnswer_whenTheOrchestratorIsDownInTheMeantime() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch down = new CountDownLatch(1);
        try (JobWorker ignored = worker(job -> {
            charges.incrementAndGet();
            started.countDown();
            down.await();
            return Answer.complete();
        })) {
            long instance = scenario.start(Map.of());
            assertThat(started.await(30, TimeUnit.SECONDS)).isTrue();

            Orchestrator.stop();
            down.countDown();
            Thread.sleep(3_000);
            Orchestrator.start();

            assertFinished(instance);
            assertThat(charges).hasValue(1);
        }
    }

    @Test
    void shouldSkipTheStep_whenAnEarlierRunFinishedIt() throws Exception {
        String token = Orchestrator.admin().createToken("WORKER");
        try (TestWorker lost = new TestWorker(token, scenario.jobType(), scenario.jobType(), Map.of())) {
            Map<String, Object> settings = new HashMap<>(SHORT_LIMITS);
            settings.put("rerunPolicy", "RERUN");
            scenario.configure(settings);
            long instance = scenario.start(Map.of());
            TestWorker.Job job = lost.next();
            lost.claim(job);
            lost.call(job, "effects/charge/begin", Map.of("beginToken", "t"));
            lost.call(job, "effects/charge/finish", Map.of("result", "receipt-of-the-first-run"));
            lost.close();

            List<String> receipts = new CopyOnWriteArrayList<>();
            try (JobWorker ignored = worker(again -> {
                receipts.add(again.once("charge", String.class, () -> MessageFormat.format("charged again {0}", charges.incrementAndGet())));
                return Answer.complete();
            })) {
                assertFinished(instance);
            }

            assertThat(receipts).containsExactly("receipt-of-the-first-run");
            assertThat(charges).hasValue(0);
        }
    }

    @Test
    void shouldHoldTheJob_whenAStepFailedWithoutKnownOutcome() {
        try (JobWorker ignored = worker(job -> {
            job.once("charge", String.class, () -> {
                charges.incrementAndGet();
                throw new IOException("connection reset");
            });
            return Answer.complete();
        })) {
            scenario.start(Map.of());

            await().atMost(SOON).untilAsserted(() -> assertThat(scenario.state()).isEqualTo("HELD"));
            assertThat(charges).hasValue(1);
        }
    }

    @Test
    void shouldHoldTheJobAtOnce_whenAHandlerDoesNotKnowWhatHappened() {
        try (JobWorker ignored = worker(job -> {
            charges.incrementAndGet();
            throw new OutcomeUnknownException("the payment call got no answer");
        })) {
            scenario.start(Map.of());

            await().atMost(SOON).untilAsserted(() -> assertThat(scenario.state()).isEqualTo("HELD"));
            assertThat(charges).hasValue(1);
        }
    }

    @Test
    void shouldHoldTheJobAtOnce_whenItsResultCannotBeSent() {
        try (JobWorker ignored = worker(job -> {
            charges.incrementAndGet();
            return Answer.complete(Map.of("receipt", new Unreadable()));
        })) {
            scenario.start(Map.of());

            await().atMost(SOON).untilAsserted(() -> assertThat(scenario.state()).isEqualTo("HELD"));
            assertThat(charges).hasValue(1);
        }
    }

    @Test
    void shouldHoldTheJobAtOnce_whenAHandlerBreaks() {
        try (JobWorker ignored = worker(job -> {
            charges.incrementAndGet();
            throw new NoClassDefFoundError("a/missing/Library");
        })) {
            scenario.start(Map.of());

            await().atMost(SOON).untilAsserted(() -> assertThat(scenario.state()).isEqualTo("HELD"));
            assertThat(charges).hasValue(1);
        }
    }

    public static final class Unreadable {

        public String getNumber() {
            throw new IllegalStateException("not loaded");
        }
    }

    @Test
    void shouldTakeTheErrorPath_whenAHandlerThrowsABpmnError() {
        try (JobWorker ignored = worker(job -> {
            throw new BpmnError("BIZ", "no money");
        })) {
            long instance = scenario.start(Map.of());

            await().atMost(SOON).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("caught").doesNotContain("task"));
        }
    }

    @Test
    void shouldUseARetry_whenAHandlerFails() {
        List<Integer> retries = new CopyOnWriteArrayList<>();
        try (JobWorker ignored = worker(job -> {
            retries.add(job.details().retries());
            if (retries.size() == 1) {
                throw new IllegalStateException("try later");
            }
            return Answer.complete();
        })) {
            assertFinished(scenario.start(Map.of()));

            assertThat(retries).containsExactly(3, 2);
        }
    }

    @Test
    void shouldInterruptTheHandler_whenTheProcessIsCancelled() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        BlockingQueue<Boolean> cancelled = new LinkedBlockingQueue<>();
        try (JobWorker ignored = worker(job -> {
            started.countDown();
            try {
                Thread.sleep(60_000);
            } catch (InterruptedException e) {
                cancelled.add(job.cancelled());
            }
            return Answer.complete();
        })) {
            scenario.configure(SHORT_LIMITS);
            long instance = scenario.start(Map.of());
            started.await();

            Orchestrator.CAMUNDA.newCancelInstanceCommand(instance).send().join();

            assertThat(cancelled.poll(30, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void shouldTakeTheAnswerOfAnotherThread_whenTheHandlerSaysLater() throws Exception {
        BlockingQueue<Job> jobs = new LinkedBlockingQueue<>();
        try (JobWorker ignored = worker(job -> {
            jobs.add(job);
            return Answer.later();
        })) {
            scenario.configure(SHORT_LIMITS);
            long instance = scenario.start(Map.of());
            Job job = jobs.poll(30, TimeUnit.SECONDS);
            Thread.sleep(12_000);
            assertThat(job.answered()).isFalse();

            job.answer(Answer.complete(Map.of("receipt", "r-1"))).join();

            assertFinished(instance);
            assertThat(job.answered()).isTrue();
            assertThatIllegalStateException().isThrownBy(() -> job.answer(Answer.fail("too late"))).withMessageContaining("its answer already");
            assertThat(jobs).as("the job ran once").isEmpty();
        }
    }

    @Test
    void shouldIgnoreWhatTheHandlerReturns_whenItAnsweredBefore() {
        try (JobWorker ignored = worker(job -> {
            job.answer(Answer.complete(Map.of("receipt", "r-1")));
            throw new IllegalStateException("after the answer");
        })) {
            long instance = scenario.start(Map.of());

            assertFinished(instance);
            assertThat(scenario.runs()).hasSize(1);
        }
    }

    @Test
    void shouldTellTheOtherThread_whenItsAnswerCannotBeTaken() throws Exception {
        BlockingQueue<Job> jobs = new LinkedBlockingQueue<>();
        try (JobWorker ignored = worker(job -> {
            jobs.add(job);
            return Answer.later();
        })) {
            scenario.configure(SHORT_LIMITS);
            long instance = scenario.start(Map.of());
            Job job = jobs.poll(30, TimeUnit.SECONDS);
            Orchestrator.CAMUNDA.newCancelInstanceCommand(instance).send().join();
            await().atMost(SOON).until(job::cancelled);

            assertThatThrownBy(() -> job.answer(Answer.complete()).join()).hasCauseInstanceOf(CancellationException.class);

            scenario.start(Map.of());
            Job notAListener = jobs.poll(30, TimeUnit.SECONDS);
            assertThatThrownBy(() -> notAListener.answer(Answer.deny("only listeners can")).join()).hasCauseInstanceOf(RefusedException.class);
            await().atMost(SOON).untilAsserted(() -> assertThat(scenario.runs().toString()).contains("FAILED"));
        }
    }

    @Test
    void shouldFinishTheCurrentJob_whenTheWorkerIsClosed() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        JobWorker worker = worker(job -> {
            started.countDown();
            Thread.sleep(2_000);
            return Answer.complete();
        });
        long instance = scenario.start(Map.of());
        started.await();

        worker.close();

        assertThat(worker.state()).isEqualTo(WorkerState.STOPPED);
        assertFinished(instance);
    }

    @Test
    void shouldStop_whenAPersonDrainsTheWorker() {
        try (JobWorker worker = worker(job -> Answer.complete())) {
            assertThat(worker.state()).isEqualTo(WorkerState.RUNNING);

            Orchestrator.admin().post(MessageFormat.format("/v1/workers/{0}/drain", worker.id()), null);

            await().atMost(SOON).untilAsserted(() -> assertThat(worker.state()).isEqualTo(WorkerState.STOPPED));
        }
    }

    @Test
    void shouldStartOneProcess_whenACommandIsRepeated() {
        Map<String, Object> command = Map.of("processDefinitionId", scenario.jobType());

        Map<?, ?> first = client.camunda().command(scenario.jobType(), "POST", "/process-instances", command, Map.class);
        Map<?, ?> second = client.camunda().command(scenario.jobType(), "POST", "/process-instances", command, Map.class);

        assertThat(second).isEqualTo(first);
        assertThat(client.camunda().get("/topology", Map.class)).containsKey("brokers");
        assertThatThrownBy(() -> client.camunda().search("/jobs/activation", Map.of(), Map.class)).isInstanceOf(RefusedException.class);
    }

    @Test
    void shouldSayWhy_whenTheTokenMayNotServeTheJobType() {
        try (ZeebeOrch stranger = client(Orchestrator.admin().createToken("VIEWER"))) {
            assertThatThrownBy(() -> stranger.worker(scenario.jobType()).handler(job -> null).open()).isInstanceOfSatisfying(RefusedException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.DENY_GRANT));
        }
    }

    private static ZeebeOrch client(String token) {
        return ZeebeOrch.builder().url(Orchestrator.url()).token(token).name("test").broker("redis", Orchestrator.redisUri()).build();
    }

    private JobWorker worker(JobHandler handler) {
        return client.worker(scenario.jobType()).handler(handler).open();
    }

    private void assertFinished(long instance) {
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("task", "end"));
    }
}
