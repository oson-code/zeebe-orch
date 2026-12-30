package uz.osoncode.zeebeorch.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.camunda.client.api.search.response.Variable;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.orchestrator.support.Ports;
import uz.osoncode.zeebeorch.orchestrator.support.Scenario;

/** Workers written in Scala, from the source code to the finished process, with the sandbox as strict as in production. */
class ScalaWorkerIT {

    private static final Duration SOON = Duration.ofSeconds(40);
    private static final String VOLUME = MessageFormat.format("zeebe-orch-e2e-{0}", UUID.randomUUID());

    private static GenericContainer<?> sandbox;
    private static GenericContainer<?> runtime;

    private final Scenario scenario = new Scenario();
    private final ManagedVersions versions = new ManagedVersions(scenario, "SCALA");
    private final PaymentService payments = new PaymentService();

    @BeforeAll
    static void start() {
        // not the brokers of the test class before
        Orchestrator.startWith(Map.of());
        String token = Orchestrator.admin().createToken("RUNTIME");
        sandbox = Containers.scalaSandbox(VOLUME);
        runtime = Containers.scalaRuntime(token, VOLUME, Ports.free()).withEnv("EGRESS_OPENED_HOSTS", "localhost").dependsOn(sandbox);
        runtime.start();
    }

    @AfterAll
    static void stop() {
        runtime.stop();
        sandbox.stop();
        DockerClientFactory.instance().client().removeVolumeCmd(VOLUME).exec();
    }

    @AfterEach
    void close() {
        payments.close();
    }

    @Test
    void shouldFinishTheProcess_withCaseClassesASecretAndACallOutside() {
        versions.deploy(Map.of("sourceCode", """
                import zeebeorch.*

                case class Payment(sum: Long, url: String) derives ReadWriter
                case class Receipt(receipt: String) derives ReadWriter
                case class Result(receipt: String, sum: Long, brokers: Int) derives ReadWriter

                object Charge extends Worker:
                  def handle(job: Job, ctx: Ctx): Answer =
                    val payment = job.as[Payment]
                    println(s"the key is ${ctx.secrets("API_KEY")}")
                    val receipt = ctx.once("charge"):
                      ctx.http.post(payment.url, json = payment, headers = Map("Authorization" -> ctx.secrets("API_KEY"))).as[Receipt]
                    complete(Result(receipt.receipt, payment.sum, ctx.camunda.get("/topology")("brokers").arr.size))
                """, "secrets", Map.of("API_KEY", ManagedVersions.secret(scenario, "s3cr3t-value")), "egressAllowlist", List.of(payments.host()), "camundaPermissions", List.of("GET /topology")));

        long instance = scenario.start(Map.of("sum", 5, "url", payments.url("/charge")));

        await().atMost(SOON).untilAsserted(() -> assertThat(variables(instance)).containsEntry("receipt", "\"r1\"").containsEntry("sum", "5").containsEntry("brokers", "1"));
        assertThat(payments.keys).containsExactly("s3cr3t-value");
        assertThat(runtime.getLogs()).contains("the key is ***API_KEY***").doesNotContain("s3cr3t-value");
        assertThat(sandbox.getLogs()).doesNotContain("s3cr3t-value");
    }

    @Test
    void shouldUseLibrariesFromMavenCentral_whenTheVersionNamesThem() {
        versions.deploy(Map.of("sourceCode", """
                import cats.data.ValidatedNec
                import cats.syntax.all.*
                import org.apache.commons.text.similarity.LevenshteinDistance
                import zeebeorch.*

                object Check extends Worker:
                  private def positive(name: String, value: Int): ValidatedNec[String, Int] = if value > 0 then value.validNec else s"$name is not positive".invalidNec

                  def handle(job: Job, ctx: Ctx): Answer =
                    val problems = (positive("sum", job.variables("sum").num.toInt), positive("fee", job.variables("fee").num.toInt)).tupled.fold(_.toList, _ => Nil)
                    complete(ujson.Obj("problems" -> problems.mkString("; "), "distance" -> LevenshteinDistance.getDefaultInstance.apply("order", "border").toInt))
                """, "libraries", Map.of("org.typelevel::cats-core", "2.13.0", "org.apache.commons:commons-text", "1.14.0")));

        long instance = scenario.start(Map.of("sum", -1, "fee", 0));

        await().atMost(SOON).untilAsserted(() -> assertThat(variables(instance)).containsEntry("problems", "\"sum is not positive; fee is not positive\"").containsEntry("distance", "1"));
    }

    @Test
    void shouldTellTheAuthor_whenALibraryDoesNotExist() {
        JsonNode built = versions.publish(Map.of("sourceCode", "object A", "libraries", Map.of("org.typelevel::cats-core", "0.0.0")));

        assertThat(built.get("buildStatus").asString()).isEqualTo("FAILED");
        assertThat(built.get("buildLog").asString()).contains("could not be downloaded", "org.typelevel:cats-core_3:0.0.0");
    }

    @Test
    void shouldFindNothingToReach_whateverTheCodeTries() {
        versions.deploy(Map.of("sourceCode", """
                import zeebeorch.*
                import java.nio.file.*
                import scala.sys.process.*
                import scala.util.Try

                object Curious extends Worker:
                  def handle(job: Job, ctx: Ctx): Answer =
                    def tried(what: => Any): String = Try(what).fold(_ => "refused", _.toString)
                    complete(ujson.Obj(
                      "user" -> tried("id -u".!!.trim.toInt >= 20000),
                      "groups" -> tried("id -G".!!.trim.split(" ").length),
                      "network" -> tried(java.net.Socket("1.1.1.1", 53)),
                      "names" -> tried(java.net.InetAddress.getByName("example.com")),
                      "write" -> tried(Seq("/", "/tmp", "/work", "/app", ".", "/run/zeebe-orch").filter(folder => Try(Files.writeString(Path.of(folder, "x"), "x")).isSuccess).mkString),
                      "others" -> tried(Files.list(Path.of("/work")).count),
                      "socket" -> tried(java.nio.channels.SocketChannel.open(java.net.UnixDomainSocketAddress.of("/run/zeebe-orch/sandbox.sock"))),
                      "sandbox" -> tried(Files.readString(Path.of("/proc/1/environ"))),
                      "root" -> tried(Seq("setpriv", "--reuid", "0", "id").!!),
                      "stop" -> tried(Seq("kill", "-9", "1").!!)
                    ))
                """));

        long instance = scenario.start(Map.of());

        await().atMost(SOON).untilAsserted(() -> assertThat(variables(instance)).hasSize(10));
        assertThat(variables(instance)).containsEntry("user", "\"true\"").containsEntry("groups", "\"1\"").containsEntry("write", "\"\"");
        assertThat(variables(instance)).extractingByKeys("network", "names", "others", "socket", "sandbox", "root", "stop").containsOnly("\"refused\"");
    }

    @Test
    void shouldHoldTheJob_whenTheCodeHasToBeStopped() {
        versions.deploy(Map.of("sourceCode", """
                import zeebeorch.*
                import scala.sys.process.*

                object Stuck extends Worker:
                  def handle(job: Job, ctx: Ctx): Answer =
                    ctx.http.post(job.variables("url").str, json = "x")
                    // a program that wants to outlive the worker
                    Seq("sleep", "987654").run()
                    while true do ()
                    complete()
                """, "limits", Map.of("timeoutSeconds", 20, "cpuSeconds", 1, "heapMb", 64, "outputKb", 64, "concurrency", 1), "egressAllowlist", List.of(payments.host())));

        scenario.start(Map.of("url", payments.url("/charge")));

        await().atMost(SOON).untilAsserted(() -> assertThat(scenario.state()).isEqualTo("HELD"));
        assertThat(scenario.runs().get(0).toString()).contains("processor time");
        assertThat(payments.charges).as("nobody pays twice").hasValue(1);
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(sandbox.execInContainer("sh", "-c", "cat /proc/[0-9]*/cmdline").getStdout()).doesNotContain("987654"));
    }

    /** Each version has a Linux user of its own. Stopping one must neither touch the others nor be mistaken for a failure because of them. */
    @Test
    void shouldStopOneVersion_whileAnotherGoesOn() {
        Scenario steady = new Scenario();
        new ManagedVersions(steady, "SCALA").deploy(Map.of("sourceCode", """
                import zeebeorch.*

                object Steady extends Worker:
                  def handle(job: Job, ctx: Ctx): Answer = complete()
                """));
        assertFinishes(steady);
        versions.deploy(Map.of("sourceCode", """
                import zeebeorch.*

                object Endless extends Worker:
                  def handle(job: Job, ctx: Ctx): Answer =
                    while true do ()
                    complete()
                """, "limits", Map.of("timeoutSeconds", 20, "cpuSeconds", 1, "heapMb", 64, "outputKb", 64, "concurrency", 1)));

        scenario.start(Map.of());

        await().atMost(SOON).untilAsserted(() -> assertThat(scenario.state()).isEqualTo("HELD"));
        assertFinishes(steady);
        assertThat(sandbox.getLogs()).doesNotContain("do not stop");
    }

    private static void assertFinishes(Scenario scenario) {
        long instance = scenario.start(Map.of());
        await().atMost(SOON).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("end"));
    }

    @Test
    void shouldTellTheAuthor_whenTheCodeCannotBeCompiled() {
        JsonNode built = versions.publish(Map.of("sourceCode", "import zeebeorch.*\nobject A extends Worker:\n  def handle(job: Job, ctx: Ctx): Answer = 5"));

        assertThat(built.get("buildStatus").asString()).isEqualTo("FAILED");
        assertThat(built.get("buildLog").asString()).contains("Worker.scala:3:");
    }

    private static Map<String, String> variables(long instance) {
        return Orchestrator.CAMUNDA.newVariableSearchRequest().filter(filter -> filter.processInstanceKey(instance)).send().join().items().stream().collect(Collectors.toMap(Variable::getName, Variable::getValue));
    }
}
