package uz.osoncode.zeebeorch.runtime.js.sandbox;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.runtime.exception.HostCallException;
import uz.osoncode.zeebeorch.runtime.sandbox.GuestInput;
import uz.osoncode.zeebeorch.runtime.sandbox.Sandbox;

/** What code finds in {@code ctx}. */
@Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class WorkerContextTest {

    private final FakeHost host = new FakeHost();

    @Test
    void shouldSendJsonAndReadJson_overHttp() {
        host.on("http", arguments -> Map.of("status", 201, "headers", Map.of("x", "y"), "body", "{\"id\":7}"));

        JsonNode variables = variables("""
                const answer = await ctx.http.post('https://api.example.com/pay', { json: { sum: 5 }, headers: { 'X-Key': ctx.secrets.KEY }, query: { q: 'a b', none: null } });
                return { status: answer.status, ok: answer.ok, id: answer.json().id, header: answer.headers.x };""");

        assertThat(variables.toString()).isEqualTo("{\"status\":201,\"ok\":true,\"id\":7,\"header\":\"y\"}");
        assertThat(host.calls.getFirst().arguments().toString()).isEqualTo("{\"method\":\"POST\",\"url\":\"https://api.example.com/pay?q=a%20b\",\"headers\":{\"content-type\":\"application/json\",\"x-key\":\"s3cr3t\"},\"body\":\"{\\\"sum\\\":5}\"}");
    }

    @Test
    void shouldCallCamunda_withReadsAndCommandsApart() {
        host.on("camunda", arguments -> Map.of("processInstanceKey", "1"));

        variables("""
                await ctx.camunda.get('/topology');
                await ctx.camunda.search('/process-instances/search', { filter: {} });
                await ctx.camunda.post('/process-instances', { processDefinitionId: 'p' }, { idempotencyKey: 'k' });""");

        assertThat(host.calls).extracting(call -> call.arguments().toString()).containsExactly("{\"method\":\"GET\",\"path\":\"/topology\"}",
                "{\"method\":\"POST\",\"path\":\"/process-instances/search\",\"body\":{\"filter\":{}},\"search\":true}",
                "{\"method\":\"POST\",\"path\":\"/process-instances\",\"body\":{\"processDefinitionId\":\"p\"},\"idempotencyKey\":\"k\"}");
    }

    @Test
    void shouldDoAStepOnlyOnce_whenTheJobRunsAgain() {
        host.on("http", arguments -> Map.of("status", 200, "headers", Map.of(), "body", "{\"receipt\":\"r1\"}"));
        String code = "return { receipt: await ctx.once('charge', async () => (await ctx.http.post('https://pay')).json().receipt) }";

        assertThat(variables(code).get("receipt").asString()).isEqualTo("r1");
        assertThat(variables(code).get("receipt").asString()).isEqualTo("r1");

        assertThat(host.operations()).containsExactly("once.begin", "http", "once.finish", "once.begin");
    }

    @Test
    void shouldLetAPersonDecide_whenAStepMayHaveHappened() {
        host.failing("http", true);

        assertThat(run("await ctx.once('charge', () => ctx.http.post('https://pay'))").get("type").asString()).isEqualTo("unknown");
        assertThat(run("await ctx.once('charge', () => { throw new Error('bug after the call') })").get("type").asString()).isEqualTo("unknown");
        assertThat(run("await ctx.http.post('https://pay')").get("type").asString()).isEqualTo("unknown");
        assertThat(run("try { await ctx.http.post('https://pay') } catch {} throw new Error('later')").get("type").asString()).as("nobody dealt with it").isEqualTo("unknown");
        assertThat(run("try { await ctx.http.post('https://pay') } catch { return ctx.fail('checked it') }").get("type").asString()).as("the code decided itself").isEqualTo("fail");
        assertThat(host.operations()).doesNotContain("once.release");
    }

    @Test
    void shouldAllowAnotherTry_whenAStepCertainlyDidNotHappen() {
        host.failing("http", false);

        assertThat(run("await ctx.once('charge', () => ctx.http.post('https://pay'))").get("type").asString()).isEqualTo("fail");
        assertThat(run("await ctx.once('charge', () => { throw new StepNotDone('declined') })").at("/failure/errorMessage").asString()).contains("declined");
        assertThat(host.operations()).filteredOn("once.release"::equals).hasSize(2);
    }

    @Test
    void shouldNotAllowAnotherTry_whenAnEarlierCallOfTheStepWentThrough() {
        host.on("http", arguments -> {
            if (arguments.get("url").asString().endsWith("second")) {
                throw HostCallException.harmless("HttpRefused", "not allowed");
            }
            return Map.of("status", 200, "headers", Map.of(), "body", "");
        });

        assertThat(run("await ctx.once('both', async () => { await ctx.http.post('https://first'); await ctx.http.post('https://second') })").get("type").asString()).isEqualTo("unknown");
        assertThat(host.operations()).doesNotContain("once.release");
    }

    @Test
    void shouldLog_throughTheHost() {
        variables("ctx.log.info('hello', { a: 1 }); console.warn('x', { b: 2 }, new Error('oops').message)");

        assertThat(host.logged()).containsExactly("hello", "x {\"b\":2} oops");
        assertThat(host.calls.get(1).arguments().get("level").asString()).isEqualTo("WARN");
    }

    @Test
    void shouldOfferWhatLibrariesExpect() {
        host.on("http", arguments -> Map.of("status", 404, "headers", Map.of("content-type", "text/plain"), "body", Base64.getEncoder().encodeToString("yo‘q 🙂".getBytes(StandardCharsets.UTF_8))));

        JsonNode variables = variables("""
                const order = [];
                setTimeout(() => order.push('late'), 50);
                setTimeout(() => order.push('early'), 5);
                const interval = setInterval(() => { order.push('tick'); if (order.filter((x) => x === 'tick').length === 2) clearInterval(interval); }, 10);
                queueMicrotask(() => order.push('first'));
                await ctx.sleep(100);
                const answer = await fetch('https://api.example.com', { method: 'PUT', body: 'ж', signal: AbortSignal.timeout(500) });
                const bytes = new Uint8Array([1, 2, 255]);
                const copy = structuredClone({ at: new Date(5), map: new Map([['a', { b: 1 }]]) });
                return {
                  order, ok: answer.ok, type: answer.headers.get('Content-Type'), text: await answer.text(),
                  utf8: new TextDecoder().decode(new TextEncoder().encode('ғалаба € 😀')), broken: new TextDecoder().decode(new Uint8Array([0x61, 0xe2, 0x82, 0x62])),
                  base64: btoa(atob(btoa('any'))), uuid: crypto.randomUUID(), clone: [copy.at.getTime(), copy.map.get('a').b], money: new Intl.NumberFormat('en').format(1234.5),
                };""");

        assertThat(variables.get("order").toString()).isEqualTo("[\"first\",\"early\",\"tick\",\"tick\",\"late\"]");
        assertThat(variables.get("ok").asBoolean()).isFalse();
        assertThat(variables.get("type").asString()).isEqualTo("text/plain");
        assertThat(variables.get("text").asString()).isEqualTo("yo‘q 🙂");
        assertThat(variables.get("utf8").asString()).isEqualTo("ғалаба € 😀");
        assertThat(variables.get("broken").asString()).isEqualTo("a\ufffdb");
        assertThat(variables.get("base64").asString()).isEqualTo("YW55");
        assertThat(variables.get("uuid").asString()).isEqualTo("00000000-0000-4000-8000-000000000000");
        assertThat(variables.get("clone").toString()).isEqualTo("[5,1]");
        assertThat(variables.get("money").asString()).isEqualTo("1,234.5");
        assertThat(host.calls.stream().filter(call -> call.operation().equals("http")).findFirst().orElseThrow().arguments().get("bodyBase64").asString()).isEqualTo("0LY=");
    }

    private JsonNode variables(String code) {
        JsonNode answer = run(code);
        assertThat(answer.get("type").asString()).as(answer.toString()).isEqualTo("complete");
        return answer.at("/completion/variables");
    }

    private JsonNode run(String code) {
        try (Sandbox sandbox = JsSandboxTest.open(MessageFormat.format("export default async function (job, ctx) '{' {0} '}'", code))) {
            return JsonMapper.shared().readTree(sandbox.run(new GuestInput("{}", "{\"KEY\":\"s3cr3t\"}"), host));
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
