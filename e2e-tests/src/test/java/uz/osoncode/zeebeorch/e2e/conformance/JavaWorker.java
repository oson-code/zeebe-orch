package uz.osoncode.zeebeorch.e2e.conformance;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.text.MessageFormat;
import java.util.HashMap;
import java.util.Map;
import uz.osoncode.zeebeorch.api.answer.Failure;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.BpmnError;
import uz.osoncode.zeebeorch.client.Job;
import uz.osoncode.zeebeorch.client.JobHandler;
import uz.osoncode.zeebeorch.client.OutcomeUnknownException;
import uz.osoncode.zeebeorch.client.ZeebeOrch;

/** The worker program of the conformance suite, written with the Java client. */
public final class JavaWorker {

    /** With this variable, long work goes on in a thread of its own after the handler returned. */
    static final String ANSWER_LATER = "ANSWER_LATER";

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final String SERVICE = System.getenv("SERVICE_URL");
    private static final Map<String, JobHandler> CASES = Map.of(
            "echo", JavaWorker::echo,
            "nothing", job -> null,
            "fail", job -> Answer.fail(new Failure(0, null, "failed on purpose", null)),
            "error", job -> {
                throw new BpmnError("E1", "declined", Map.of("reason", "limit"));
            },
            "bug", job -> {
                throw new IllegalStateException("broken on purpose");
            },
            "work", System.getenv(ANSWER_LATER) == null ? JavaWorker::work : JavaWorker::workAside,
            "once", JavaWorker::once,
            "unknown", job -> {
                call("POST", "charges", job);
                throw new OutcomeUnknownException("no answer from the bank");
            });

    private JavaWorker() {
    }

    public static void main(String[] arguments) throws InterruptedException {
        ZeebeOrch client = ZeebeOrch.builder().url(System.getenv("ORCHESTRATOR_URL")).token(System.getenv("ORCHESTRATOR_TOKEN")).name("conformance")
                .broker(System.getenv("BROKER"), System.getenv("BROKER_URI")).build();
        client.worker(System.getenv("JOB_TYPE")).concurrency(2).handler(job -> CASES.get(job.variable("case", String.class)).handle(job)).open();
        Runtime.getRuntime().addShutdownHook(new Thread(client::close));
        Thread.currentThread().join();
    }

    private static Answer echo(Job job) {
        Map<String, Object> variables = new HashMap<>();
        variables.put("echo", job.variables().get("value"));
        variables.put("key", job.idempotencyKey());
        variables.put("region", job.headers().get("region"));
        return Answer.complete(variables);
    }

    private static Answer work(Job job) throws Exception {
        call("POST", "started", job);
        try {
            while (!call("GET", "released", job).equals("true")) {
                Thread.sleep(100);
            }
        } catch (InterruptedException e) {
            // cleared by the exception, so this call still works
            call("POST", "cancelled", job);
            throw e;
        }
        return Answer.complete(Map.of("worked", true));
    }

    /** Nobody interrupts a thread that the client doesn't know, so it asks. */
    private static Answer workAside(Job job) {
        Thread.ofVirtual().start(() -> {
            try {
                call("POST", "started", job);
                while (!job.cancelled() && !call("GET", "released", job).equals("true")) {
                    Thread.sleep(100);
                }
                if (job.cancelled()) {
                    call("POST", "cancelled", job);
                } else {
                    job.answer(Answer.complete(Map.of("worked", true)));
                }
            } catch (IOException | InterruptedException e) {
                job.answer(Answer.fail(e.toString()));
            }
        });
        return Answer.later();
    }

    private static Answer once(Job job) throws Exception {
        Integer receipt = job.once("charge", Integer.class, () -> Integer.valueOf(call("POST", "charges", job)));
        return job.attempt() == 1 ? Answer.fail(new Failure(1, 0L, "again", null)) : Answer.complete(Map.of("receipt", receipt));
    }

    private static String call(String method, String what, Job job) throws IOException, InterruptedException {
        URI address = URI.create(MessageFormat.format("{0}/{1}/{2}", SERVICE, what, job.variable("name", String.class)));
        return HTTP.send(HttpRequest.newBuilder(address).method(method, HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString()).body();
    }
}
