package uz.osoncode.zeebeorch.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.camunda.client.CamundaClient;
import io.camunda.client.api.response.ActivatedJob;
import io.camunda.client.api.response.DocumentReferenceResponse;
import io.camunda.client.api.worker.JobClient;
import io.camunda.client.jobhandling.DocumentContext;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.client.CamundaApi;
import uz.osoncode.zeebeorch.client.Job;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.orchestrator.support.Scenario;
import uz.osoncode.zeebeorch.spring.ProcessInstanceKey;
import uz.osoncode.zeebeorch.spring.Variable;
import uz.osoncode.zeebeorch.spring.ZeebeOrchAutoConfiguration;
import uz.osoncode.zeebeorch.spring.ZeebeOrchWorker;

/** What a Spring Boot program has to write: one dependency, three settings and a method. */
class SpringStarterIT {

    private final Scenario scenario = scenario();

    private static final Map<String, Object> SHORT_LIMITS = Map.of("zeebeTimeoutSeconds", 10, "leaseTtlSeconds", 5, "reconnectGraceSeconds", 2);

    private static Scenario scenario() {
        Orchestrator.start();
        return new Scenario();
    }

    record Receipt(String receipt, int charged) {
    }

    /** The worker. */
    static class Payments {

        @ZeebeOrchWorker(value = "${payments.job-type}", concurrency = 2)
        Receipt charge(Job job) {
            return new Receipt(MessageFormat.format("r-{0}", job.key()), job.variable("amount", Integer.class));
        }
    }

    /** A worker as one would write it for Camunda, except for its annotation. */
    static class CamundaStyle {

        private final BlockingQueue<Object> seen = new LinkedBlockingQueue<>();

        @ZeebeOrchWorker(type = "${payments.job-type}")
        Receipt charge(@Variable int amount, @ProcessInstanceKey long instance, ActivatedJob job, CamundaApi camunda) {
            DocumentReferenceResponse invoice = job.getDocumentReferences("invoice").getFirst();
            byte[] content = camunda.get(MessageFormat.format("/documents/{0}?storeId={1}&contentHash={2}", invoice.getDocumentId(), invoice.getStoreId(), invoice.getContentHash()), byte[].class);
            seen.addAll(List.of(instance, job.getProcessInstanceKey(), job.getElementId(), job.getVariablesAsType(Map.class).get("amount"), invoice.getMetadata().getFileName(), new String(content, StandardCharsets.UTF_8)));
            return new Receipt("r-1", amount);
        }
    }

    record Bill(DocumentContext bill) {
    }

    /** Works on its jobs in threads of its own, and answers with Camunda's client. */
    static class ByHand {

        private final AtomicInteger charges = new AtomicInteger();

        @ZeebeOrchWorker(type = "${payments.job-type}", autoComplete = false)
        void charge(JobClient client, ActivatedJob job) {
            Thread.ofVirtual().start(() -> {
                charges.incrementAndGet();
                pause(Duration.ofSeconds(12));
                client.newCompleteCommand(job).variable("receipt", "r-1").send().join();
            });
        }

        private static void pause(Duration time) {
            try {
                Thread.sleep(time);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Returns a document, and starts something in Camunda with Camunda's own client. */
    static class Billing {

        @ZeebeOrchWorker(type = "${payments.job-type}")
        Bill bill(CamundaClient camunda, ActivatedJob job) {
            camunda.newPublishMessageCommand().messageName(job.getType()).correlationKey("billed").timeToLive(Duration.ofMinutes(1)).send().join();
            return new Bill(DocumentContext.result().addDocument("bill.pdf", document -> document.content("%PDF").contentType("application/pdf")).build());
        }
    }

    @Test
    void shouldServeTheJobType_whenABeanMethodIsAnnotated() {
        application(Orchestrator.admin().createToken("WORKER")).withBean(Payments.class).run(context -> {
            assertThat(context).hasNotFailed();

            assertFinished(scenario.start(Map.of("amount", 150)));
        });
    }

    @Test
    void shouldGiveTheMethodWhatCamundaWould_whenItTakesCamundasTypes() {
        DocumentReferenceResponse invoice = Orchestrator.CAMUNDA.newCreateDocumentCommand().content("%PDF").fileName("invoice.pdf").contentType("application/pdf").send().join();
        // reading documents is a right of its own, because they are process data
        String token = Orchestrator.admin().post("/v1/tokens", Map.of("name", "payments", "grants", List.of(Map.of("role", "WORKER"), Map.of("role", "OPERATOR")))).body().get("token").asString();

        application(token).withBean(CamundaStyle.class).run(context -> {
            assertThat(context).hasNotFailed();
            long instance = scenario.start(Map.of("amount", 150, "invoice", List.of(invoice)));

            assertFinished(instance);
            assertThat(context.getBean(CamundaStyle.class).seen).containsExactly(instance, instance, "task", 150, "invoice.pdf", "%PDF");
        });
    }

    @Test
    void shouldWaitForTheAnswer_whenTheMethodEndsItsJobsByHand() {
        application(Orchestrator.admin().createToken("WORKER")).withBean(ByHand.class).run(context -> {
            assertThat(context).hasNotFailed();
            scenario.configure(SHORT_LIMITS);

            long instance = scenario.start(Map.of());

            assertFinished(instance);
            assertThat(variable(instance, "receipt")).isEqualTo("\"r-1\"");
            assertThat(context.getBean(ByHand.class).charges).as("12 s are longer than the lease and than Zeebe's timeout").hasValue(1);
            assertThat(scenario.runs()).hasSize(1);
        });
    }

    @Test
    void shouldUploadTheDocument_whenTheMethodReturnsOne() {
        String token = Orchestrator.admin().post("/v1/tokens", Map.of("name", "billing", "grants", List.of(Map.of("role", "WORKER"), Map.of("role", "OPERATOR")))).body().get("token").asString();
        application(token).withBean(Billing.class).run(context -> {
            assertThat(context).hasNotFailed();

            long instance = scenario.start(Map.of());

            assertFinished(instance);
            JsonNode bill = JsonMapper.shared().readTree(variable(instance, "bill")).get(0);
            assertThat(bill.at("/metadata/fileName").asString()).isEqualTo("bill.pdf");
            try (InputStream content = Orchestrator.CAMUNDA.newDocumentContentGetRequest(bill.get("documentId").asString()).storeId(bill.get("storeId").asString()).contentHash(bill.get("contentHash").asString()).send().join()) {
                assertThat(content).hasContent("%PDF");
            }
        });
    }

    private static String variable(long instance, String name) {
        return Orchestrator.CAMUNDA.newVariableSearchRequest().filter(filter -> filter.processInstanceKey(instance).name(name)).withFullValues().send().join().singleItem().getValue();
    }

    private ApplicationContextRunner application(String token) {
        return new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(ZeebeOrchAutoConfiguration.class))
                .withPropertyValues(MessageFormat.format("payments.job-type={0}", scenario.jobType()), MessageFormat.format("zeebe-orch.url={0}", Orchestrator.url()),
                        MessageFormat.format("zeebe-orch.token={0}", token), MessageFormat.format("zeebe-orch.brokers.redis.uri={0}", Orchestrator.redisUri()));
    }

    private void assertFinished(long instance) {
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("task", "end"));
    }
}
