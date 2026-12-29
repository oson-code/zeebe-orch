package uz.osoncode.zeebeorch.runtime.js.sandbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.Future;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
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

@Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class JsSandboxTest {

    private static final VersionLimits LIMITS = new VersionLimits(3, 1, 64, 64, 2);

    private final FakeHost host = new FakeHost();

    @Test
    void shouldReturnTheVariables_whenTheCodeReturnsAnObject() {
        JsonNode answer = run("export default async (job, ctx) => ({ sum: job.variables.a + 1, key: ctx.secrets.KEY.length })");

        assertThat(answer.toString()).isEqualTo("{\"type\":\"complete\",\"completion\":{\"variables\":{\"sum\":42,\"key\":6}}}");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "undefined | {\"type\":\"complete\",\"completion\":{\"variables\":{}}}",
            "ctx.complete({a:1},{businessId:'b'}) | {\"type\":\"complete\",\"completion\":{\"variables\":{\"a\":1},\"businessId\":\"b\"}}",
            "ctx.fail('no',{retries:2,backoffMs:5}) | {\"type\":\"fail\",\"failure\":{\"errorMessage\":\"no\",\"retries\":2,\"retryBackoffMs\":5}}",
            "ctx.error('E1','bad') | {\"type\":\"error\",\"error\":{\"errorCode\":\"E1\",\"errorMessage\":\"bad\"}}",
            "ctx.deny('no') | {\"type\":\"complete\",\"completion\":{\"taskResult\":{\"denied\":true,\"deniedReason\":\"no\"}}}",
            "ctx.correct({assignee:'x'}) | {\"type\":\"complete\",\"completion\":{\"taskResult\":{\"corrections\":{\"assignee\":\"x\"}}}}",
            "ctx.activate([{elementId:'A'}]) | {\"type\":\"complete\",\"completion\":{\"adHocResult\":{\"activateElements\":[{\"elementId\":\"A\"}]}}}",
            "(() => { throw new BpmnError('E2','x') })() | {\"type\":\"error\",\"error\":{\"errorCode\":\"E2\",\"errorMessage\":\"x\"}}"})
    void shouldGiveTheRightAnswer_forEachKindOfResult(String result, String expected) {
        assertThat(run(MessageFormat.format("export default async (job, ctx) => {0}", result))).isEqualTo(JsonMapper.shared().readTree(expected));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"[1]|a list", "5|a number", "new Promise(() => '{' '}')|never happens", "(() => '{' throw new Error('boom') '}')()|boom", "null.x|null"})
    void shouldFailTheJob_whenTheCodeIsWrong(String result, String expected) {
        JsonNode answer = run(MessageFormat.format("export default async (job, ctx) => {0}", result.replace("'{'", "{").replace("'}'", "}")));

        assertThat(answer.get("type").asString()).isEqualTo("fail");
        assertThat(answer.at("/failure/errorMessage").asString()).contains(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"[1]|a list", "('{' n: 10n '}')|JSON", "new Promise(() => '{' '}')|never happens"})
    void shouldNotRunTheCodeAgain_whenOnlyItsResultIsWrong(String result, String expected) {
        host.on("http", arguments -> JsonMapper.shared().readTree("{\"status\":200,\"headers\":{},\"body\":\"\"}"));

        JsonNode answer = run(MessageFormat.format("export default async (job, ctx) => '{' await ctx.http.post(''http://bank''); return {0} '}'", result.replace("'{'", "{").replace("'}'", "}")));

        assertThat(answer.get("type").asString()).isEqualTo("unknown");
        assertThat(answer.get("message").asString()).contains(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"while (true) {}|CPU", "const a = []; while (true) a.push(new Array(100000).fill(1.5))|MEMORY", "await ctx.http.get('http://x')|TIME"})
    void shouldStopTheCode_whenItBreaksALimit(String code, KillReason reason) {
        host.on("http", arguments -> host.hang());

        try (Sandbox sandbox = open(MessageFormat.format("export default async (job, ctx) => '{' if (job.variables.a) '{' {0} '}' return '{'ok: true'}' '}'", code))) {
            assertThatThrownBy(() -> sandbox.run(input("{\"variables\":{\"a\":41}}"), host)).isInstanceOfSatisfying(SandboxKilledException.class, e -> assertThat(e.reason()).isEqualTo(reason));

            assertThat(run(sandbox, "{\"variables\":{}}").get("type").asString()).as("the next job runs normally").isEqualTo("complete");
        }
    }

    @Test
    void shouldStopTheCodeAtOnce_whenTheJobIsCancelled() throws InterruptedException {
        CountDownLatch waiting = new CountDownLatch(1);
        host.on("http", arguments -> {
            waiting.countDown();
            return host.hang();
        });
        AtomicReference<Throwable> seen = new AtomicReference<>();
        try (Sandbox sandbox = open("export default async (job, ctx) => { await ctx.http.get('http://x'); while (true) {} }")) {
            Thread handler = Thread.ofVirtual().start(() -> {
                try {
                    sandbox.run(input("{}"), host);
                } catch (Throwable e) {
                    seen.set(e);
                }
            });
            waiting.await();
            handler.interrupt();

            assertThat(handler.join(Duration.ofSeconds(2))).isTrue();
            assertThat(seen.get()).isInstanceOf(InterruptedException.class);
        }
    }

    @Test
    void shouldReachNothingOutside_whateverTheCodeTries() {
        String found = run("""
                export default async () => ({
                  found: ['Java', 'Polyglot', 'Graal', 'Packages', 'load', 'loadWithNewGlobal', 'print', 'process', 'require', 'java', 'javax', 'com']
                    .filter((name) => globalThis[name] !== undefined),
                  dynamicImport: await import('/etc/passwd').then(() => 'loaded', () => 'refused'),
                })""").at("/completion/variables").toString();

        assertThat(found).isEqualTo("{\"found\":[],\"dynamicImport\":\"refused\"}");
        assertThat(host.calls).isEmpty();
    }

    @Test
    void shouldKeepNothing_betweenJobs() {
        try (Sandbox sandbox = open("let seen = 0; export default async () => { globalThis.total = (globalThis.total ?? 0) + 1; Array.prototype.leak = 1; return { seen: ++seen, total } }")) {
            run(sandbox, "{}");

            assertThat(run(sandbox, "{}").at("/completion/variables").toString()).isEqualTo("{\"seen\":1,\"total\":1}");
        }
    }

    @Test
    void shouldRunJobsSideBySide_whenSeveralArrive() throws Exception {
        CountDownLatch both = new CountDownLatch(2);
        host.on("http", arguments -> {
            both.countDown();
            try {
                assertThat(both.await(2, TimeUnit.SECONDS)).isTrue();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Map.of("status", 200, "headers", Map.of(), "body", "");
        });
        try (Sandbox sandbox = open("export default async (job, ctx) => ({ ok: (await ctx.http.get('http://x')).ok })"); ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<JsonNode> first = threads.submit(() -> run(sandbox, "{}"));
            Future<JsonNode> second = threads.submit(() -> run(sandbox, "{}"));

            assertThat(List.of(first.get(), second.get())).allSatisfy(answer -> assertThat(answer.at("/completion/variables/ok").asBoolean()).isTrue());
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"export default async functio(|bundle.mjs:1", "const x = 1|no default function", "export default 5|no default function", "while (true) {}; export default () => 1|cannot be loaded",
            "throw new Error('at the start'); export default () => 1|at the start"})
    void shouldRefuseTheVersion_whenItsCodeCannotRun(String code, String expected) {
        assertThatThrownBy(() -> open(code)).isInstanceOf(BrokenProgramException.class).hasMessageContaining(expected);
    }

    private JsonNode run(String code) {
        try (Sandbox sandbox = open(code)) {
            return run(sandbox, "{\"variables\":{\"a\":41}}");
        }
    }

    private JsonNode run(Sandbox sandbox, String job) {
        try {
            return JsonMapper.shared().readTree(sandbox.run(input(job), host));
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static GuestInput input(String job) {
        return new GuestInput(job, "{\"KEY\":\"s3cr3t\"}");
    }

    static Sandbox open(String code) {
        Assignment version = new Assignment(new UUID(0, 1), new UUID(0, 2), "worker", 1, "default", "<default>", "pay", WorkerLanguage.JAVASCRIPT, "redis", "d", "g", DesiredState.RUNNING, LIMITS, List.of(), List.of());
        return new JsSandboxFactory().open(version, new Program(version.versionId(), code.getBytes(StandardCharsets.UTF_8), "", Map.of()));
    }
}
