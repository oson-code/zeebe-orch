package uz.osoncode.zeebeorch.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.camunda.client.CamundaClient;
import io.camunda.client.api.search.enums.ProcessInstanceState;
import java.net.URI;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.Job;
import uz.osoncode.zeebeorch.client.RefusedException;
import uz.osoncode.zeebeorch.client.ZeebeOrch;
import uz.osoncode.zeebeorch.orchestrator.support.Api;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.zeebe.connection.CamundaClients;
import uz.osoncode.zeebeorch.zeebe.connection.CamundaEnvironment;
import uz.osoncode.zeebeorch.zeebe.enums.CamundaAuth;
import uz.osoncode.zeebeorch.zeebe.support.Bpmn;

/** A Camunda with sign-in, separate tenants and two physical tenants, as in production. */
class SecuredCamundaIT {

    private static final Duration SOON = Duration.ofSeconds(60);
    private static final String BANK = "bank-a";
    private static final String OTHER_BANK = "bank-b";
    private static final GenericContainer<?> CAMUNDA = new GenericContainer<>("camunda/camunda:8.10.16").withExposedPorts(26500, 8080, 9600)
            .withCopyFileToContainer(MountableFile.forClasspathResource("camunda/secured.yaml", 0644), "/usr/local/camunda/config/application.yaml")
            .waitingFor(Wait.forHttp("/actuator/health/status").forPort(9600).withStartupTimeout(Duration.ofSeconds(100)));

    private static CamundaClient main;
    private static CamundaClient second;

    private final String id = MessageFormat.format("s{0}", UUID.randomUUID().toString().replace("-", "").substring(0, 12));

    @BeforeAll
    static void start() {
        CAMUNDA.start();
        main = CamundaClients.create(environment("secured", null));
        second = CamundaClients.create(environment("second", "second"));
        // users exist a moment after the start
        List.of(main, second).forEach(client -> await().atMost(SOON).ignoreExceptions().until(() -> !client.newTopologyRequest().send().join().getBrokers().isEmpty()));
        List.of(BANK, OTHER_BANK).forEach(tenant -> {
            main.newCreateTenantCommand().tenantId(tenant).name(tenant).send().join();
            main.newAssignUserToTenantCommand().username("demo").tenantId(tenant).send().join();
        });
        main.newAssignUserToTenantCommand().username(BANK).tenantId(BANK).send().join();
        Orchestrator.startWith(settings());
    }

    @AfterAll
    static void stop() {
        Orchestrator.startWith(Map.of());
        main.close();
        second.close();
        CAMUNDA.stop();
    }

    @Test
    void shouldGiveJobsToTheirTenantOnly_whenCamundaKeepsTenantsApart() {
        deploy(main, BANK);
        List<String> tenants = new CopyOnWriteArrayList<>();
        try (ZeebeOrch bank = client("secured", BANK, "WORKER"); ZeebeOrch others = client("secured", "<default>", "WORKER")) {
            bank.worker(id).handler(job -> note(tenants, job)).open();
            others.worker(id).handler(job -> note(tenants, job)).open();

            long instance = main.newCreateInstanceCommand().bpmnProcessId(id).latestVersion().tenantId(BANK).send().join().getProcessInstanceKey();

            assertFinished(main, instance);
            assertThat(tenants).containsExactly(BANK);
        }
    }

    @Test
    void shouldHideOtherTenants_whenATokenBelongsToOne() {
        deploy(main, BANK);
        deploy(main, OTHER_BANK);
        Map<String, Object> search = Map.of("filter", Map.of("processDefinitionId", id));
        try (ZeebeOrch bank = client("secured", BANK, "OPERATOR")) {
            await().atMost(SOON).untilAsserted(() -> assertThat(count(bank.camunda(BANK).search("/process-definitions/search", search, Map.class))).isEqualTo(1));
            await().atMost(SOON).untilAsserted(() -> assertThat(Orchestrator.admin().post("/v1/environments/secured/camunda/v2/process-definitions/search", search).body().at("/page/totalItems").asInt()).as("what an administrator sees").isEqualTo(2));
            assertThat(count(bank.camunda(BANK).search("/process-definitions/search", search, Map.class))).as("what the bank sees").isEqualTo(1);
            assertThatThrownBy(() -> bank.camunda().search("/process-definitions/search", search, Map.class)).isInstanceOfSatisfying(RefusedException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.DENY_GRANT));
            assertThatThrownBy(() -> bank.camunda(OTHER_BANK).search("/process-definitions/search", search, Map.class)).isInstanceOf(RefusedException.class);
        }
    }

    @Test
    void shouldUseTheRightCluster_whenAnEnvironmentIsAPhysicalTenant() {
        deploy(second, "<default>");
        List<String> seen = new CopyOnWriteArrayList<>();
        try (ZeebeOrch other = client("second", "<default>", "WORKER")) {
            other.worker(id).handler(job -> {
                seen.add(job.envelope().environment());
                return Answer.complete();
            }).open();

            long instance = second.newCreateInstanceCommand().bpmnProcessId(id).latestVersion().send().join().getProcessInstanceKey();

            assertFinished(second, instance);
            assertThat(seen).containsExactly("second");
        }
        Api admin = Orchestrator.admin();
        Map<String, Object> search = Map.of("filter", Map.of("processDefinitionId", id));
        assertThat(admin.post("/v1/environments/second/camunda/v2/process-definitions/search", search).body().at("/page/totalItems").asInt()).isEqualTo(1);
        assertThat(admin.post("/v1/environments/secured/camunda/v2/process-definitions/search", search).body().at("/page/totalItems").asInt()).isZero();
    }

    @Test
    void shouldAdministerTheCluster_withItsOwnSignIn() {
        String secret = Orchestrator.admin().createToken("ADMIN");
        try (ZeebeOrch admin = ZeebeOrch.builder().url(Orchestrator.url()).token(secret).environment("secured").build(); ZeebeOrch bank = client("secured", BANK, "OPERATOR")) {
            assertThat(admin.cluster().get("/status", Map.class)).containsEntry("status", "HEALTHY");
            assertThat(admin.cluster().get("/topology", Map.class)).containsKey("brokers");
            assertThatThrownBy(() -> bank.cluster().get("/status", Map.class)).isInstanceOf(RefusedException.class);
        }
        assertThat(Orchestrator.admin().get("/v1/environments/second/camunda/cluster/v2/topology").code()).as("closed unless configured").isEqualTo(ErrorCode.DENY_GRANT.name());
    }

    private static Answer note(List<String> tenants, Job job) {
        tenants.add(job.envelope().tenantId());
        return Answer.complete();
    }

    private void deploy(CamundaClient camunda, String tenant) {
        camunda.newDeployResourceCommand().addResourceStringUtf8(Bpmn.serviceTask(id, id, ""), MessageFormat.format("{0}.bpmn", id)).tenantId(tenant).send().join();
    }

    private static void assertFinished(CamundaClient camunda, long instance) {
        await().atMost(SOON).untilAsserted(() -> assertThat(camunda.newProcessInstanceSearchRequest().filter(filter -> filter.processInstanceKey(instance).state(ProcessInstanceState.COMPLETED)).send().join().items()).hasSize(1));
    }

    private static int count(Map<?, ?> answer) {
        return ((Number) ((Map<?, ?>) answer.get("page")).get("totalItems")).intValue();
    }

    private static ZeebeOrch client(String environment, String tenant, String role) {
        Map<String, Object> token = Map.of("name", tenant, "grants", List.of(Map.of("role", role, "environment", environment, "tenantId", tenant)));
        String secret = Orchestrator.admin().post("/v1/tokens", token).body().get("token").asString();
        return ZeebeOrch.builder().url(Orchestrator.url()).token(secret).environment(environment).tenantId(tenant).name(environment).broker("redis", Orchestrator.redisUri()).build();
    }

    private static CamundaEnvironment environment(String name, String physicalTenant) {
        return new CamundaEnvironment(name, URI.create(address(26500)), URI.create(address(8080)), true, true, physicalTenant,
                new CamundaEnvironment.Credentials(CamundaAuth.BASIC, "demo", "demo", null, null, null), Duration.ofSeconds(10));
    }

    private static String address(int port) {
        return MessageFormat.format("http://{0}:{1}", CAMUNDA.getHost(), String.valueOf(CAMUNDA.getMappedPort(port)));
    }

    private static Map<String, String> settings() {
        Map<String, String> settings = new HashMap<>();
        for (String name : List.of("secured", "second")) {
            String prefix = MessageFormat.format("services.camunda.environments.{0}", name);
            settings.put(MessageFormat.format("{0}.grpc-address", prefix), address(26500));
            settings.put(MessageFormat.format("{0}.rest-address", prefix), address(8080));
            settings.put(MessageFormat.format("{0}.auth.method", prefix), "basic");
            settings.put(MessageFormat.format("{0}.auth.client-id", prefix), "demo");
            settings.put(MessageFormat.format("{0}.auth.secret", prefix), "demo");
        }
        // one environment uses each protocol
        settings.put("services.camunda.environments.second.prefer-rest", "false");
        settings.put("services.camunda.environments.second.physical-tenant-id", "second");
        settings.put("services.camunda.environments.secured.gateway-areas", "RECOVERY");
        settings.put("services.camunda.environments.secured.cluster-auth.method", "basic");
        settings.put("services.camunda.environments.secured.cluster-auth.client-id", "root");
        settings.put("services.camunda.environments.secured.cluster-auth.secret", "a-long-password");
        settings.put("services.camunda.environments.secured.tenants.bank-a.method", "basic");
        settings.put("services.camunda.environments.secured.tenants.bank-a.client-id", BANK);
        settings.put("services.camunda.environments.secured.tenants.bank-a.secret", BANK);
        return settings;
    }
}
