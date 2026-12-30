package uz.osoncode.zeebeorch.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

import java.text.MessageFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service.CanaryGuard;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service.FlowMetrics;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteApi;
import uz.osoncode.zeebeorch.orchestrator.support.Api;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.orchestrator.support.Scenario;
import uz.osoncode.zeebeorch.orchestrator.support.TestWorker;

/** Where jobs go when workers come, go and compete. */
class RoutingIT {

    private static String token;

    private final Api admin = Orchestrator.admin();

    @BeforeAll
    static void start() {
        Orchestrator.start();
        token = Orchestrator.admin().createToken("WORKER");
    }

    @Test
    void shouldShareTheJobs_whenASecondWorkerJoinsThePool() {
        Scenario scenario = new Scenario();
        try (TestWorker first = worker(scenario, "a", Map.of()); TestWorker second = worker(scenario, "b", Map.of())) {
            assertThat(second.poolId()).isEqualTo(first.poolId());
            assertThat(second.registration().at("/subscriptions/0/decision").asString()).isEqualTo("MERGE_POOL");
        }
    }

    @Test
    void shouldGiveEachJobTypeItsOwnConsumerGroup() {
        Scenario scenario = new Scenario();
        List<Map<String, String>> jobTypes = List.of(Map.of("jobType", scenario.jobType()), Map.of("jobType", MessageFormat.format("{0}-other", scenario.jobType())));

        JsonNode subscriptions = register(scenario, "a", Map.of("jobTypes", jobTypes)).body().get("subscriptions");

        assertThat(subscriptions).extracting(subscription -> subscription.get("consumerGroup").asString()).doesNotHaveDuplicates().hasSize(2);
    }

    @Test
    void shouldRefuseTheWorker_whenItUsesTheSameJobTypeOnAnotherChannel() {
        Scenario scenario = new Scenario();
        try (TestWorker ignored = worker(scenario, "a", Map.of())) {
            Api.Answer refused = register(scenario, "b", Map.of("channel", Map.of("transport", "redis", "destination", MessageFormat.format("{0}-other", scenario.jobType()))));

            assertThat(refused.status()).isEqualTo(409);
            assertThat(refused.code()).isEqualTo("ROUTE_CONFLICT");
        }
    }

    @Test
    void shouldGiveAWorkerIdToAnotherToken_onlyWhenItKnowsTheOwnerEpoch() {
        Scenario scenario = new Scenario();
        long epoch = register(scenario, "a", Map.of()).body().get("ownerEpoch").asLong();
        Api stranger = Orchestrator.anonymous().withToken(admin.createToken("WORKER"));
        Map<String, Object> request = Map.of("workerId", name(scenario, "a"), "environment", "default", "tenantId", "<default>", "jobTypes", List.of(Map.of("jobType", scenario.jobType())));

        assertThat(epoch).as("not a number that can be guessed").isGreaterThan(1_000_000);
        assertThat(stranger.post("/v1/workers/register", request).code()).isEqualTo("FENCE_REJECT");
        Map<String, Object> knowing = new HashMap<>(request);
        knowing.put("ownerEpoch", epoch);
        assertThat(stranger.post("/v1/workers/register", knowing).body().get("ownerEpoch").asLong()).isEqualTo(epoch + 1);
    }

    @Test
    void shouldSplitTheJobs_whenACanaryGetsAShare() throws Exception {
        Scenario scenario = new Scenario();
        try (TestWorker stable = worker(scenario, "a", Map.of()); TestWorker canary = worker(scenario, "b", canary(scenario))) {
            JsonNode route = scenario.route();
            assertThat(weights(route)).containsEntry(stable.poolId(), 10_000).containsEntry(canary.poolId(), 0);
            setWeights(route, Map.of(stable.poolId(), 5_000, canary.poolId(), 5_000));

            for (int i = 0; i < 40; i++) {
                scenario.start(Map.of("n", i));
            }

            int toCanary = drain(canary);
            int toStable = drain(stable);
            assertThat(toCanary + toStable).isEqualTo(40);
            assertThat(toCanary).isBetween(8, 32);
        }
    }

    @Test
    void shouldTakeTheCanaryOutOfTraffic_whenItsJobsFail() throws Exception {
        Scenario scenario = new Scenario();
        try (TestWorker stable = worker(scenario, "a", Map.of()); TestWorker canary = worker(scenario, "b", canary(scenario))) {
            guard(scenario.route());
            setWeights(scenario.route(), Map.of(stable.poolId(), 1, canary.poolId(), 9_999));
            for (int i = 0; i < 8; i++) {
                scenario.start(Map.of());
            }

            for (TestWorker.Job job = canary.next(); job != null; job = canary.next(Duration.ofSeconds(2))) {
                canary.claim(job);
                canary.call(job, "fail", Map.of("failure", Map.of("errorMessage", "broken", "retries", 0)));
            }

            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(weights(scenario.route())).containsEntry(canary.poolId(), 0).containsEntry(stable.poolId(), 10_000));
            scenario.start(Map.of());
            assertThat(stable.next()).isNotNull();
        }
    }

    @Test
    void shouldGoOnMeasuringAndGuarding_whenABrokerIsNoLongerConfigured() {
        Scenario scenario = new Scenario();
        try (TestWorker stable = worker(scenario, "a", Map.of()); TestWorker canary = worker(scenario, "b", canary(scenario))) {
            guard(scenario.route());
            setWeights(scenario.route(), Map.of(stable.poolId(), 5_000, canary.poolId(), 5_000));
            moveToARemovedBroker(UUID.fromString(canary.poolId()));

            assertThatCode(() -> Orchestrator.bean(FlowMetrics.class).refresh()).doesNotThrowAnyException();
            assertThatCode(() -> Orchestrator.bean(CanaryGuard.class).check()).doesNotThrowAnyException();
        }
    }

    @Test
    void shouldGiveNoNewJobs_whenAWorkerDrains() throws Exception {
        Scenario scenario = new Scenario();
        try (TestWorker worker = worker(scenario, "a", Map.of())) {
            scenario.start(Map.of());
            TestWorker.Job running = worker.next();
            worker.claim(running);

            assertThat(admin.post(MessageFormat.format("/v1/workers/{0}/drain", name(scenario, "a")), null).status()).isEqualTo(204);
            Api.Answer heartbeat = worker.heartbeat();
            scenario.start(Map.of());

            assertThat(heartbeat.body().get("desiredState").asString()).isEqualTo("DRAINING");
            assertThat(heartbeat.body().get("inFlight").asInt()).isEqualTo(1);
            assertThat(worker.next(Duration.ofSeconds(4))).isNull();
            assertThat(worker.complete(running, Map.of()).status()).isEqualTo(202);
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(worker.heartbeat().body().get("desiredState").asString()).isEqualTo("STOPPED"));
        }
    }

    @Test
    void shouldRefuseTheLateAnswer_whenTheWorkerWasEvicted() throws Exception {
        Scenario scenario = new Scenario();
        try (TestWorker evicted = worker(scenario, "a", Map.of())) {
            scenario.start(Map.of());
            TestWorker.Job job = evicted.next();
            evicted.claim(job);

            assertThat(admin.post(MessageFormat.format("/v1/workers/{0}/evict", name(scenario, "a")), null).status()).isEqualTo(204);

            Api.Answer late = evicted.complete(job, Map.of("receipt", "late"));
            assertThat(late.status()).isEqualTo(409);
            assertThat(late.code()).isEqualTo("STALE_LEASE");
            assertThat(scenario.state()).isEqualTo("HELD");
            assertThat(admin.get(MessageFormat.format("/v1/dispatches/{0}", job.envelope().dispatchId())).body().at("/answers/lateAnswer/payload/variables/receipt").asString()).isEqualTo("late");
        }
    }

    @Test
    void shouldWaitWithoutUsingRetries_whenNoWorkerIsThere() throws Exception {
        Scenario scenario = new Scenario();
        long instance = scenario.start(Map.of());
        Thread.sleep(1500);

        try (TestWorker worker = worker(scenario, "a", Map.of())) {
            TestWorker.Job job = worker.next();

            assertThat(job.envelope().job().retries()).isEqualTo(3);
            worker.claim(job);
            assertThat(worker.complete(job, Map.of()).status()).isEqualTo(202);
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("end"));
        }
    }

    private static TestWorker worker(Scenario scenario, String suffix, Map<String, Object> more) {
        return new TestWorker(token, name(scenario, suffix), scenario.jobType(), more);
    }

    private static Api.Answer register(Scenario scenario, String suffix, Map<String, Object> more) {
        Map<String, Object> request = new HashMap<>(Map.of("workerId", name(scenario, suffix), "environment", "default", "tenantId", "<default>", "jobTypes", List.of(Map.of("jobType", scenario.jobType()))));
        request.putAll(more);
        return Orchestrator.anonymous().withToken(token).post("/v1/workers/register", request);
    }

    /** Otherwise trouble of the version in use would move all traffic to the one that is only being tried out. */
    @Test
    void shouldMakeTheFirstPoolTheMainOne_whenItRegistersAsACanary() {
        Scenario scenario = new Scenario();
        try (TestWorker first = worker(scenario, "a", canary(scenario));
             TestWorker second = worker(scenario, "b", Map.of("canary", true, "channel", Map.of("transport", "redis", "destination", MessageFormat.format("{0}-second", scenario.jobType()))))) {
            assertThat(scenario.route().get("targets")).extracting(target -> target.get("poolId").asString(), target -> target.get("role").asString(), target -> target.get("weightBp").asInt())
                    .containsExactlyInAnyOrder(tuple(first.poolId(), "PRIMARY", 10_000), tuple(second.poolId(), "CANARY", 0));
        }
    }

    private static Map<String, Object> canary(Scenario scenario) {
        return Map.of("canary", true, "channel", Map.of("transport", "redis", "destination", MessageFormat.format("{0}-canary", scenario.jobType())));
    }

    private static String name(Scenario scenario, String suffix) {
        return MessageFormat.format("{0}-{1}", scenario.jobType(), suffix);
    }

    private void guard(JsonNode route) {
        Map<String, Object> limits = Map.of("enabled", true, "windowSeconds", 300, "minSamples", 5, "maxErrorBp", 1000, "maxFailBp", 1000, "maxLeaseTimeoutBp", 1000, "maxBrokerLag", 1000);
        assertThat(admin.put(MessageFormat.format("/v1/routes/{0}/guardrail", route.get("id").asString()), limits).status()).isEqualTo(204);
    }

    /** What is left when someone takes a broker out of the settings while a pool still uses it. */
    private static void moveToARemovedBroker(UUID pool) {
        Orchestrator.bean(JdbcClient.class).sql("UPDATE worker_pool SET transport = 'kafka' WHERE id = ?").params(pool).update();
        RouteApi routes = Orchestrator.bean(RouteApi.class);
        routes.poolChanged(pool);
        await().until(() -> routes.current().pools().get(pool).transport().equals("kafka"));
    }

    private void setWeights(JsonNode route, Map<String, Integer> weights) {
        List<Map<String, Object>> targets = new ArrayList<>();
        for (JsonNode target : route.get("targets")) {
            String pool = target.get("poolId").asString();
            targets.add(Map.of("poolId", pool, "role", target.get("role").asString(), "weightBp", weights.get(pool)));
        }
        assertThat(admin.put(MessageFormat.format("/v1/routes/{0}", route.get("id").asString()), Map.of("version", route.get("version").asLong(), "settings", route.get("settings"), "targets", targets)).status()).isEqualTo(204);
    }

    private static Map<String, Integer> weights(JsonNode route) {
        Map<String, Integer> weights = new HashMap<>();
        route.get("targets").forEach(target -> weights.put(target.get("poolId").asString(), target.get("weightBp").asInt()));
        return weights;
    }

    private static int drain(TestWorker worker) throws InterruptedException {
        int count = 0;
        while (worker.next(Duration.ofSeconds(3)) != null) {
            count++;
        }
        return count;
    }
}
