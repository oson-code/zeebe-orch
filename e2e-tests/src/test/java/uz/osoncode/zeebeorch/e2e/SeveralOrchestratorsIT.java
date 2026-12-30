package uz.osoncode.zeebeorch.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.text.MessageFormat;
import java.time.Duration;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.Job;
import uz.osoncode.zeebeorch.client.JobWorker;
import uz.osoncode.zeebeorch.client.ZeebeOrch;
import uz.osoncode.zeebeorch.ledger.enums.DispatchState;
import uz.osoncode.zeebeorch.orchestrator.support.Api;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.orchestrator.support.Scenario;

/** Two orchestrators share the work, and nothing is lost or done twice when one of them dies. */
class SeveralOrchestratorsIT {

    private static final int EARLY = 150;
    private static final int LATE = 50;
    /** A killed orchestrator keeps the jobs it just fetched until Zeebe's timeout, so the test makes that short. */
    private static final Map<String, Object> SHORT_LIMITS = Map.of("zeebeTimeoutSeconds", 10, "leaseTtlSeconds", 5);

    private static ZeebeOrch client;

    private final Scenario scenario = new Scenario();
    private final Map<Long, Integer> charges = new ConcurrentHashMap<>();

    @BeforeAll
    static void start() {
        // not the brokers of the test class before
        Orchestrator.startWith(Map.of());
        client = ZeebeOrch.builder().url(Orchestrator.url()).token(Orchestrator.admin().createToken("WORKER")).broker("redis", Orchestrator.redisUri()).build();
    }

    @AfterAll
    static void stop() {
        client.close();
    }

    @Test
    void shouldFinishEveryJobOnce_whenOneOrchestratorDies() {
        try (JobWorker ignored = client.worker(scenario.jobType()).concurrency(8).handler(this::charge).open(); SecondOrchestrator second = startSecond()) {
            start(EARLY);
            await().atMost(Duration.ofSeconds(40)).until(() -> second.tookJobsOf(scenario.jobType()));

            second.kill();
            assertThat(charges).as("jobs done before one died").hasSizeLessThan(EARLY);
            start(LATE);

            await().atMost(Duration.ofSeconds(90)).untilAsserted(() -> assertThat(states()).containsOnly(Map.entry("COMPLETED", EARLY + LATE)));
            assertThat(charges).hasSize(EARLY + LATE).allSatisfy((job, times) -> assertThat(times).as("runs of job %d", job).isEqualTo(1));
        }
    }

    private Answer charge(Job job) throws InterruptedException {
        charges.merge(job.key(), 1, Integer::sum);
        Thread.sleep(200);
        return Answer.complete();
    }

    private void start(int instances) {
        IntStream.range(0, instances).parallel().forEach(number -> scenario.start(Map.of("number", number)));
    }

    /** The second one must know the limits before it fetches its first job. */
    private SecondOrchestrator startSecond() {
        scenario.configure(SHORT_LIMITS);
        SecondOrchestrator second = new SecondOrchestrator();
        await().atMost(Duration.ofSeconds(60)).until(second::ready);
        return second;
    }

    /** @return how many runs are in which state. */
    private Map<String, Integer> states() {
        Map<String, Integer> states = new TreeMap<>();
        for (DispatchState state : DispatchState.values()) {
            Api.Answer answer = Orchestrator.admin().get(MessageFormat.format("/v1/dispatches?jobType={0}&state={1}&pageSize=1", scenario.jobType(), state));
            states.merge(state.name(), answer.body().get("totalElements").asInt(), Integer::sum);
        }
        states.values().removeIf(count -> count == 0);
        return states;
    }
}
