package uz.osoncode.zeebeorch.runtime.scala.sandbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;
import uz.osoncode.zeebeorch.api.runtime.Assignment;
import uz.osoncode.zeebeorch.api.runtime.Program;
import uz.osoncode.zeebeorch.api.runtime.VersionLimits;
import uz.osoncode.zeebeorch.runtime.enums.KillReason;
import uz.osoncode.zeebeorch.runtime.exception.BrokenProgramException;
import uz.osoncode.zeebeorch.runtime.exception.SandboxKilledException;
import uz.osoncode.zeebeorch.runtime.sandbox.GuestInput;
import uz.osoncode.zeebeorch.runtime.sandbox.Sandbox;
import uz.osoncode.zeebeorch.runtime.scala.build.ScalaCompiler;
import uz.osoncode.zeebeorch.runtime.scala.library.Library;
import uz.osoncode.zeebeorch.runtime.scala.library.ScalaArtifact;

@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class ScalaSandboxTest {

    private static final TestSandbox SANDBOX = new TestSandbox();
    private static final VersionLimits LIMITS = new VersionLimits(4, 1, 64, 64, 2);
    /** One worker with all cases, because compiling takes seconds. The variable {@code case} picks one. */
    private static final String SOURCE = """
            import zeebeorch.*

            case class Payment(sum: Long, account: String, fee: BigDecimal = 0) derives ReadWriter
            case class Receipt(id: String, sum: Long, fee: BigDecimal = 0, note: Option[String] = None) derives ReadWriter

            object Everything extends Worker:
              private var jobs = 0

              def handle(job: Job, ctx: Ctx): Answer =
                jobs += 1
                job.variables("case").str match
                  case "typed" =>
                    val payment = job.as[Payment]
                    complete(Receipt(payment.account + ctx.secrets("KEY").length, payment.sum, payment.fee), Some("b-1"))
                  case "count" => complete(ujson.Obj("jobs" -> jobs, "attempt" -> job.attempt, "header" -> job.headers("h")))
                  case "nothing" => null
                  case "list" => complete(Seq(1, 2))
                  case "fail" => fail("no", retries = Some(2), backoffMs = Some(5))
                  case "error" => throw BpmnError("E1", "bad", ujson.Obj("a" -> 1))
                  case "deny" => deny("no")
                  case "correct" => correct(TaskCorrections(assignee = Some("x"), candidateUsers = Some(Seq("y")), priority = Some(3)))
                  case "activate" => activate(Seq(Activation("A", ujson.Obj("v" -> 1))), cancelOthers = true)
                  case "bug" => throw RuntimeException("boom")
                  case "todo" => ???
                  case "deep" => def f(n: Int): Int = f(n + 1) + 1; complete(ujson.Obj("n" -> f(0)))
                  case "http" =>
                    val answer = ctx.http.post("https://pay/x", json = Payment(5, "é"), headers = Map("X-Key" -> ctx.secrets("KEY")), query = Map("q" -> "a b"))
                    complete(ujson.Obj("status" -> answer.status, "ok" -> answer.ok, "id" -> answer.json("id")))
                  case "camunda" =>
                    ctx.camunda.search("/process-instances/search")
                    ctx.camunda.post("/messages/publication", ujson.Obj("name" -> "m"), idempotencyKey = Some("k"))
                    complete()
                  case "once" => complete(ujson.Obj("receipt" -> ctx.once("charge")(ctx.http.post("https://pay", json = "x").json("receipt").str)))
                  case "once-declined" => ctx.once[Int]("charge")(throw StepNotDone("declined")); complete()
                  case "once-bug" => ctx.once("charge") { if jobs > 0 then throw RuntimeException("after the call"); 1 }; complete()
                  case "swallowed" =>
                    try ctx.http.post("https://pay", json = "x") catch case _: HostError => ()
                    throw RuntimeException("later")
                  case "log" => ctx.log.warn("careful", ujson.Obj("a" -> 1)); println("printed"); complete()
                  case "loop" => while true do (); complete()
                  case "memory" => val all = collection.mutable.ListBuffer.empty[Array[Long]]; while true do all += Array.fill(100000)(1L); complete()
                  case "exit" => sys.exit(0)
                  case "forge" => java.io.FileOutputStream(java.io.FileDescriptor.out).write("X{}\\n".getBytes); Thread.sleep(2000); complete()
                  case "background" =>
                    Thread(() => { Thread.sleep(300); ctx.http.get("https://late"); () }).start()
                    complete()
                  case "environment" => complete(ujson.Obj("names" -> sys.env.keys.toSeq.sorted.mkString(",")))
            """;
    private static byte[] archive;

    private final FakeHost host = new FakeHost();
    private Sandbox sandbox;

    @BeforeAll
    static void compile() throws InterruptedException {
        ScalaCompiler.Compiled result = new ScalaCompiler(SANDBOX.programs, SANDBOX.properties, JsonMapper.shared()).compile(SOURCE, List.of());
        assertThat(result.artifact()).as(result.log()).isNotNull();
        archive = new ScalaArtifact(result.artifact(), List.of()).toBytes();
    }

    @AfterAll
    static void stop() throws IOException {
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(SANDBOX.leftOvers()).isEmpty());
        SANDBOX.close();
    }

    @BeforeEach
    void open() {
        sandbox = open(archive);
    }

    @AfterEach
    void close() {
        sandbox.close();
    }

    @Test
    void shouldKeepLargeNumbersExact_whenVariablesAreRead() throws InterruptedException {
        String answer = sandbox.run(input("typed", ",\"sum\":9007199254740993,\"account\":\"acc\",\"fee\":12.5"), host);

        assertThat(answer).isEqualTo("{\"type\":\"complete\",\"completion\":{\"variables\":{\"id\":\"acc6\",\"sum\":9007199254740993,\"fee\":12.5,\"note\":null},\"businessId\":\"b-1\"}}");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "nothing | {\"type\":\"complete\",\"completion\":{\"variables\":{}}}",
            "fail | {\"type\":\"fail\",\"failure\":{\"errorMessage\":\"no\",\"retries\":2,\"retryBackoffMs\":5}}",
            "error | {\"type\":\"error\",\"error\":{\"errorCode\":\"E1\",\"errorMessage\":\"bad\",\"variables\":{\"a\":1}}}",
            "deny | {\"type\":\"complete\",\"completion\":{\"taskResult\":{\"denied\":true,\"deniedReason\":\"no\"}}}",
            "correct | {\"type\":\"complete\",\"completion\":{\"taskResult\":{\"corrections\":{\"assignee\":\"x\",\"candidateUsers\":[\"y\"],\"priority\":3}}}}",
            "activate | {\"type\":\"complete\",\"completion\":{\"adHocResult\":{\"activateElements\":[{\"elementId\":\"A\",\"variables\":{\"v\":1}}],\"completionConditionFulfilled\":false,\"cancelRemainingInstances\":true}}}"})
    void shouldGiveTheRightAnswer_forEachKindOfResult(String name, String expected) {
        assertThat(run(name)).isEqualTo(JsonMapper.shared().readTree(expected));
    }

    @ParameterizedTest
    @CsvSource({"bug, boom", "todo, NotImplementedError", "deep, StackOverflowError"})
    void shouldFailTheJob_whenTheCodeIsWrong(String name, String expected) {
        JsonNode answer = run(name);

        assertThat(answer.get("type").asString()).isEqualTo("fail");
        assertThat(answer.at("/failure/errorMessage").asString()).contains(expected);
    }

    @Test
    void shouldNotRunTheCodeAgain_whenItsResultHasNoFields() {
        JsonNode answer = run("list");

        assertThat(answer.get("type").asString()).isEqualTo("unknown");
        assertThat(answer.get("message").asString()).contains("no fields");
    }

    @ParameterizedTest
    @CsvSource({"loop, CPU", "memory, MEMORY", "http, TIME", "exit, OTHER", "forge, OTHER"})
    void shouldStopTheCode_whenItBreaksARule(String name, KillReason reason) {
        host.on("http", arguments -> host.hang());

        assertThatThrownBy(() -> sandbox.run(input(name, ""), host)).isInstanceOfSatisfying(SandboxKilledException.class, e -> assertThat(e.reason()).as(e.getMessage()).isEqualTo(reason));

        assertThat(run("nothing").get("type").asString()).as("the next job runs normally").isEqualTo("complete");
    }

    @Test
    void shouldStopTheCodeAtOnce_whenTheJobIsCancelled() throws InterruptedException {
        CountDownLatch waiting = new CountDownLatch(1);
        host.on("http", arguments -> {
            waiting.countDown();
            return host.hang();
        });
        AtomicReference<Throwable> seen = new AtomicReference<>();
        Thread handler = Thread.ofVirtual().start(() -> {
            try {
                sandbox.run(input("http", ""), host);
            } catch (Throwable e) {
                seen.set(e);
            }
        });
        waiting.await();
        handler.interrupt();

        assertThat(handler.join(Duration.ofSeconds(2))).isTrue();
        assertThat(seen.get()).isInstanceOf(InterruptedException.class);
    }

    @Test
    void shouldUseTheProgramAgain_forTheNextJob() {
        assertThat(run("count").at("/completion/variables").toString()).isEqualTo("{\"jobs\":1,\"attempt\":1,\"header\":\"v\"}");
        assertThat(run("count").at("/completion/variables/jobs").asInt()).isEqualTo(2);
    }

    @Test
    void shouldCallOut_onlyThroughTheHost() {
        host.on("http", arguments -> Map.of("status", 201, "headers", Map.of(), "body", "{\"id\":7}")).on("camunda", arguments -> Map.of());

        assertThat(run("http").at("/completion/variables").toString()).isEqualTo("{\"status\":201,\"ok\":true,\"id\":7}");
        run("camunda");

        JsonNode http = host.calls.getFirst().arguments();
        assertThat(http.get("url").asString()).isEqualTo("https://pay/x?q=a%20b");
        assertThat(http.get("headers").toString()).contains("\"X-Key\":\"s3cr3t\"", "\"content-type\":\"application/json\"");
        assertThat(new String(Base64.getDecoder().decode(http.get("bodyBase64").asString()), StandardCharsets.UTF_8)).isEqualTo("{\"sum\":5,\"account\":\"é\",\"fee\":0}");
        assertThat(host.calls.get(1).arguments().toString()).contains("\"search\":true");
        assertThat(host.calls.get(2).arguments().toString()).contains("\"idempotencyKey\":\"k\"").doesNotContain("search");
        assertThat(run("environment").at("/completion/variables/names").asString()).isEqualTo("LANG,PATH");
    }

    @Test
    void shouldDoAStepOnlyOnce_whenTheJobRunsAgain() {
        host.on("http", arguments -> Map.of("status", 200, "headers", Map.of(), "body", "{\"receipt\":\"r1\"}"));

        assertThat(run("once").at("/completion/variables/receipt").asString()).isEqualTo("r1");
        assertThat(run("once").at("/completion/variables/receipt").asString()).isEqualTo("r1");

        assertThat(host.operations()).containsExactly("once.begin", "http", "once.finish", "once.begin");
    }

    @Test
    void shouldLetAPersonDecide_whenSomethingMayHaveHappened() {
        host.failing("http", true);

        assertThat(run("once").get("type").asString()).isEqualTo("unknown");
        assertThat(run("once-bug").get("type").asString()).isEqualTo("unknown");
        assertThat(run("http").get("type").asString()).isEqualTo("unknown");
        assertThat(run("swallowed").get("type").asString()).isEqualTo("unknown");
        assertThat(host.operations()).doesNotContain("once.release");
    }

    @Test
    void shouldAllowAnotherTry_whenAStepCertainlyDidNotHappen() {
        host.failing("http", false);

        assertThat(run("once").get("type").asString()).isEqualTo("fail");
        assertThat(run("once-declined").at("/failure/errorMessage").asString()).contains("declined");
        assertThat(host.operations()).filteredOn("once.release"::equals).hasSize(2);
    }

    @Test
    void shouldLog_whatTheCodeWritesAndPrints() {
        run("log");

        assertThat(host.logged()).containsExactly("careful", "printed");
    }

    @Test
    void shouldLetThreadsReachNothing_afterTheirJob() throws InterruptedException {
        run("background");
        Thread.sleep(600);

        assertThat(host.operations()).doesNotContain("http");
    }

    @Test
    void shouldUseItsLibraries_whenTheVersionHasSome() throws InterruptedException {
        ScalaCompiler compiler = new ScalaCompiler(SANDBOX.programs, SANDBOX.properties, JsonMapper.shared());
        ScalaCompiler.Compiled shapes = compiler.compile("""
                package shapes
                import zeebeorch.*
                object Area { inline def square(side: Int): Int = side * side; def name: String = "square" }
                object Unused extends Worker { def handle(job: Job, ctx: Ctx): Answer = complete() }
                """, List.of());
        List<Library> libraries = List.of(new Library("shapes_3-1.0.jar", checksum(shapes.artifact()), shapes.artifact()));
        ScalaCompiler.Compiled result = compiler.compile("""
                import zeebeorch.*
                object Tiles extends Worker:
                  def handle(job: Job, ctx: Ctx): Answer = complete(ujson.Obj("shape" -> shapes.Area.name, "area" -> shapes.Area.square(7)))
                """, libraries);
        assertThat(result.artifact()).as(result.log()).isNotNull();

        try (Sandbox tiles = open(new ScalaArtifact(result.artifact(), libraries).toBytes()); Sandbox same = open(new ScalaArtifact(result.artifact(), libraries).toBytes())) {
            assertThat(tiles.run(input("", ""), host)).contains("\"shape\":\"square\"", "\"area\":49").isEqualTo(same.run(input("", ""), host));
        }
        assertThat(compiler.compile("import zeebeorch.*; object A extends Worker { def handle(job: Job, ctx: Ctx) = complete(shapes.Area.name) }", List.of()).log()).as("without the library").contains("shapes");
    }

    @Test
    void shouldRefuseTheVersion_whenItCannotBeLoaded() {
        assertThatThrownBy(() -> open(new byte[] {1, 2, 3})).isInstanceOf(BrokenProgramException.class);
    }

    private JsonNode run(String name) {
        try {
            return JsonMapper.shared().readTree(sandbox.run(input(name, ""), host));
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static GuestInput input(String name, String more) {
        return new GuestInput(MessageFormat.format("'{'\"key\":\"1\",\"type\":\"pay\",\"environment\":\"default\",\"tenantId\":\"t\",\"attempt\":1,\"idempotencyKey\":\"i\",\"headers\":'{'\"h\":\"v\"'}',\"variables\":'{'\"case\":\"{0}\"{1}'}}'", name, more),
                "{\"KEY\":\"s3cr3t\"}");
    }

    private static String checksum(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Sandbox open(byte[] archive) {
        Assignment version = new Assignment(new UUID(0, 1), new UUID(0, 2), "worker", 1, "default", "<default>", "pay", WorkerLanguage.SCALA, "redis", "d", "g", DesiredState.RUNNING, LIMITS, List.of(), List.of());
        return new ScalaSandboxFactory(SANDBOX.programs, JsonMapper.shared()).open(version, new Program(version.versionId(), archive, "", Map.of()));
    }
}
