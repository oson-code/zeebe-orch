package uz.osoncode.zeebeorch.orchestrator.support;

import java.text.MessageFormat;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import tools.jackson.databind.JsonNode;
import uz.osoncode.zeebeorch.transport.adapter.ConsumerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.Destination;
import uz.osoncode.zeebeorch.transport.adapter.Subscription;
import uz.osoncode.zeebeorch.transport.adapter.TransportRegistry;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;
import uz.osoncode.zeebeorch.transport.envelope.EnvelopeCodec;
import uz.osoncode.zeebeorch.transport.envelope.JobEnvelope;

/** A worker whose every step is under the test's control. It knows only Redis and HTTP. */
public final class TestWorker implements AutoCloseable {

    private final Api api;
    private final String id;
    private final BlockingQueue<Job> received = new LinkedBlockingQueue<>();
    private final ConsumerAdapter consumer;
    private final Subscription subscription;
    private final JsonNode registration;

    /** A message as this worker received it. */
    public record Job(JobEnvelope envelope, String claimId) {

        public Object variable(String name) {
            return envelope.variables().get(name);
        }
    }

    public TestWorker(String token, String id, String jobType, Map<String, Object> more) {
        this.id = id;
        this.api = Orchestrator.anonymous().withToken(token);
        Map<String, Object> request = new HashMap<>(Map.of("workerId", id, "environment", "default", "tenantId", "<default>", "jobTypes", List.of(Map.of("jobType", jobType))));
        request.putAll(more);
        Api.Answer answer = api.post("/v1/workers/register", request);
        if (answer.status() != 200) {
            throw new IllegalStateException(MessageFormat.format("registration refused: {0} {1}", answer.status(), answer.body()));
        }
        registration = answer.body();
        JsonNode channel = registration.get("subscriptions").get(0);
        consumer = TransportRegistry.discover().get("redis").createConsumer(new TransportSettings(Orchestrator.redisUri(), Map.of()));
        EnvelopeCodec codec = new EnvelopeCodec();
        subscription = consumer.subscribe(new Destination(channel.get("destination").asString(), channel.get("consumerGroup").asString()), id, 4, (message, confirm) -> {
            received.add(new Job(codec.decode(message.body()), UUID.randomUUID().toString()));
            confirm.run();
        });
    }

    public JsonNode registration() {
        return registration;
    }

    public String poolId() {
        return registration.get("subscriptions").get(0).get("poolId").asString();
    }

    /** @return the next message, or null when none comes in time. */
    public Job next(Duration limit) throws InterruptedException {
        return received.poll(limit.toMillis(), TimeUnit.MILLISECONDS);
    }

    public Job next() throws InterruptedException {
        Job job = next(Duration.ofSeconds(30));
        if (job == null) {
            throw new AssertionError("no job arrived");
        }
        return job;
    }

    public Api.Answer heartbeat() {
        return api.post(MessageFormat.format("/v1/workers/{0}/heartbeat", id), Map.of("ownerEpoch", registration.get("ownerEpoch").asLong()));
    }

    public Api.Answer claim(Job job) {
        return call(job, "heartbeat", Map.of());
    }

    public Api.Answer complete(Job job, Map<String, Object> variables) {
        return call(job, "complete", Map.of("result", Map.of("variables", variables)));
    }

    public Api.Answer call(Job job, String action, Map<String, Object> more) {
        return api.post(MessageFormat.format("/v1/leases/{0}/{1}", job.envelope().dispatchId(), action), withLease(job, more));
    }

    /** Changes the job itself, such as its retries. */
    public Api.Answer change(Job job, Map<String, Object> changes) {
        return api.send("PATCH", MessageFormat.format("/v1/leases/{0}/job", job.envelope().dispatchId()), withLease(job, changes));
    }

    private Map<String, Object> withLease(Job job, Map<String, Object> more) {
        Map<String, Object> body = new HashMap<>(more);
        body.put("lease", Map.of("workerId", id, "claimId", job.claimId(), "leaseToken", job.envelope().leaseToken(), "fencingEpoch", job.envelope().fencingEpoch()));
        return body;
    }

    /** Stops receiving, without saying goodbye. */
    @Override
    public void close() {
        subscription.close();
        consumer.close();
    }
}
