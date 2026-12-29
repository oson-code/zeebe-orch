package uz.osoncode.zeebeorch.client;

import java.net.URI;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.api.runtime.RegisterRuntimeRequest;
import uz.osoncode.zeebeorch.api.worker.RegisterRequest;
import uz.osoncode.zeebeorch.api.worker.RegisterResponse;
import uz.osoncode.zeebeorch.transport.adapter.ConsumerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.Destination;
import uz.osoncode.zeebeorch.transport.adapter.TransportRegistry;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;

/**
 * Connects a Java program to zeebe-orch.
 *
 * <pre>{@code
 * try (ZeebeOrch orch = ZeebeOrch.builder().url("https://orch.example.com").token(token).broker("redis", "redis://localhost:6379").build()) {
 *     orch.worker("charge-card").handler(job -> {
 *         String receipt = job.once("charge", String.class, () -> bank.charge(job.idempotencyKey(), job.variable("amount", Long.class)));
 *         return Answer.complete(Map.of("receipt", receipt));
 *     }).open();
 *     Thread.currentThread().join();
 * }
 * }</pre>
 */
public final class ZeebeOrch implements AutoCloseable {

    private static final int RANDOM_LENGTH = 8;

    private final Settings settings;
    private final Http http;
    private final TransportRegistry transports = TransportRegistry.discover();
    private final Map<String, ConsumerAdapter> consumers = new ConcurrentHashMap<>();
    private final List<JobWorker> workers = new CopyOnWriteArrayList<>();

    private ZeebeOrch(Settings settings) {
        this.settings = settings;
        this.http = new Http(settings.url(), settings.token(), settings.timeout(), JsonMapper.builder().build());
    }

    /** Everything a client needs to know. */
    record Settings(URI url, Supplier<String> token, String environment, String tenantId, String name, List<String> capabilities, Map<String, String> metadata,
                    Map<String, TransportSettings> brokers, Duration timeout) {
    }

    /** @return a builder. */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @param jobType the BPMN job type to serve.
     * @return a builder for the worker.
     */
    public WorkerBuilder worker(String jobType) {
        return new WorkerBuilder(this, jobType);
    }

    /**
     * @return Camunda's REST API, reached through the orchestrator. The token needs a role that allows the call.
     */
    public CamundaApi camunda() {
        return camunda(null);
    }

    /**
     * @param tenantId the tenant to act for. Needed when the token is limited to one.
     * @return Camunda's REST API, reached through the orchestrator.
     */
    public CamundaApi camunda(String tenantId) {
        return new CamundaApi(http, MessageFormat.format("/v1/environments/{0}/camunda/v2", settings.environment()), tenantId);
    }

    /**
     * For administrators: status, topology, backups, exporting and rebalancing of the whole cluster. All but the status must be
     * opened in the orchestrator's configuration first.
     *
     * @return Camunda's cluster administration API, reached through the orchestrator.
     */
    public CamundaApi cluster() {
        return new CamundaApi(http, MessageFormat.format("/v1/environments/{0}/camunda/cluster/v2", settings.environment()), null);
    }

    /** Closes all workers, which finish their jobs first. */
    @Override
    public void close() {
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            workers.forEach(worker -> threads.submit(worker::close));
        }
        consumers.values().forEach(ConsumerAdapter::close);
        http.close();
    }

    JobWorker open(WorkerBuilder description) {
        // new for every start, so two instances can never be taken for each other
        String id = MessageFormat.format("{0}-{1}", settings.name(), UUID.randomUUID().toString().substring(0, RANDOM_LENGTH));
        WorkerCalls calls = new WorkerCalls(http);
        MessageReceiver receiver = new MessageReceiver(id, description, new LeaseCalls(http), camundaFor(description), http.json());
        JobWorker worker = new JobWorker(id, registration(id, description, calls), calls,
                channel -> consumer(channel.transport()).subscribe(new Destination(channel.destination(), channel.consumerGroup()), id, description.concurrency(), receiver));
        worker.open();
        workers.add(worker);
        return worker;
    }

    private Supplier<RegisterResponse> registration(String id, WorkerBuilder description, WorkerCalls calls) {
        if (description.managedVersion() != null) {
            return () -> calls.registerVersion(description.managedVersion(), new RegisterRuntimeRequest(id, settings.metadata()));
        }
        RegisterRequest request = description.toRequest(id, settings);
        return () -> calls.register(request);
    }

    /** A version written in the UI may only make the calls it was given permission for. */
    private CamundaApi camundaFor(WorkerBuilder description) {
        return description.managedVersion() == null ? camunda(settings.tenantId()) : new CamundaApi(http, MessageFormat.format("/v1/runtime/versions/{0}/camunda/v2", description.managedVersion()), null);
    }

    private ConsumerAdapter consumer(String transport) {
        TransportSettings broker = settings.brokers().get(transport);
        if (broker == null) {
            throw new IllegalStateException(MessageFormat.format("the orchestrator sends these jobs through {0}; add its address with broker(\"{0}\", ...)", transport));
        }
        return consumers.computeIfAbsent(transport, name -> transports.get(name).createConsumer(broker));
    }

    /** Collects the settings of a client. */
    public static final class Builder {

        private URI url;
        private Supplier<String> token;
        private String environment = "default";
        private String tenantId = "<default>";
        private String name = "java-worker";
        private List<String> capabilities = List.of();
        private Map<String, String> metadata = Map.of();
        private Duration timeout = Duration.ofSeconds(10);
        private final Map<String, TransportSettings> brokers = new HashMap<>();

        private Builder() {
        }

        /**
         * @param address the address of the orchestrator.
         * @return this.
         */
        public Builder url(String address) {
            this.url = URI.create(address.endsWith("/") ? address.substring(0, address.length() - 1) : address);
            return this;
        }

        /**
         * @param secret a worker token issued by the orchestrator.
         * @return this.
         */
        public Builder token(String secret) {
            return token(() -> secret);
        }

        /**
         * @param source asked for the token before every call, for tokens that are renewed.
         * @return this.
         */
        public Builder token(Supplier<String> source) {
            this.token = source;
            return this;
        }

        /**
         * @param camundaEnvironment the Camunda environment, as named in the orchestrator; {@code default} unless set.
         * @return this.
         */
        public Builder environment(String camundaEnvironment) {
            this.environment = camundaEnvironment;
            return this;
        }

        /**
         * @param camundaTenant the Camunda tenant; {@code <default>} unless set.
         * @return this.
         */
        public Builder tenantId(String camundaTenant) {
            this.tenantId = camundaTenant;
            return this;
        }

        /**
         * @param program names this program in the orchestrator's list of workers.
         * @return this.
         */
        public Builder name(String program) {
            this.name = program;
            return this;
        }

        /**
         * @param supported what this program supports, for job types that ask for something special.
         * @return this.
         */
        public Builder capabilities(List<String> supported) {
            this.capabilities = List.copyOf(supported);
            return this;
        }

        /**
         * @param notes free text shown in the list of workers, such as the version.
         * @return this.
         */
        public Builder metadata(Map<String, String> notes) {
            this.metadata = Map.copyOf(notes);
            return this;
        }

        /**
         * @param limit how long to wait for one answer of the orchestrator.
         * @return this.
         */
        public Builder timeout(Duration limit) {
            this.timeout = limit;
            return this;
        }

        /**
         * @param transport {@code redis}, {@code kafka}, {@code rabbitmq}, {@code activemq} or a custom one.
         * @param uri       its address, such as {@code redis://localhost:6379}.
         * @return this.
         */
        public Builder broker(String transport, String uri) {
            return broker(transport, uri, Map.of());
        }

        /**
         * @param transport {@code redis}, {@code kafka}, {@code rabbitmq}, {@code activemq} or a custom one.
         * @param uri       its address.
         * @param options   further settings, named by the transport.
         * @return this.
         */
        public Builder broker(String transport, String uri, Map<String, String> options) {
            brokers.put(transport, new TransportSettings(uri, options));
            return this;
        }

        /** @return the client. */
        public ZeebeOrch build() {
            Objects.requireNonNull(url, "set the url of the orchestrator");
            Objects.requireNonNull(token, "set a token");
            return new ZeebeOrch(new Settings(url, token, environment, tenantId, name, capabilities, metadata, Map.copyOf(brokers), timeout));
        }
    }
}
