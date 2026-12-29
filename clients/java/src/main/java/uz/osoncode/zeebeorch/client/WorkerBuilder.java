package uz.osoncode.zeebeorch.client;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import uz.osoncode.zeebeorch.api.worker.RegisterRequest;

/** Describes a worker for one job type. */
public final class WorkerBuilder {

    private static final int DEFAULT_CONCURRENCY = 8;
    private static final JobHandler IGNORE = job -> null;

    private final ZeebeOrch client;
    private final String jobType;
    private int concurrency = DEFAULT_CONCURRENCY;
    private Map<String, String> headerMatchers = Map.of();
    private RegisterRequest.ChannelRequest channel;
    private boolean canary;
    private JobHandler handler;
    private JobHandler shadowHandler = IGNORE;
    private UUID managedVersion;

    WorkerBuilder(ZeebeOrch client, String jobType) {
        this.client = client;
        this.jobType = jobType;
    }

    /**
     * @param jobs how many jobs to work on at once; 8 unless set.
     * @return this.
     */
    public WorkerBuilder concurrency(int jobs) {
        this.concurrency = jobs;
        return this;
    }

    /**
     * @param headers take only jobs whose BPMN headers have exactly these values.
     * @return this.
     */
    public WorkerBuilder onlyWithHeaders(Map<String, String> headers) {
        this.headerMatchers = headers;
        return this;
    }

    /**
     * Uses a broker other than the orchestrator's default.
     *
     * @param transport   {@code redis}, {@code kafka}, {@code rabbitmq}, {@code activemq} or a custom one.
     * @param destination the topic, stream or queue; null to be assigned one.
     * @return this.
     */
    public WorkerBuilder channel(String transport, String destination) {
        this.channel = new RegisterRequest.ChannelRequest(transport, destination, null);
        return this;
    }

    /**
     * Runs beside the version already serving the job type. It gets no jobs until a person gives it a share of them.
     *
     * @param transport   the broker.
     * @param destination a topic, stream or queue of its own.
     * @return this.
     */
    public WorkerBuilder canary(String transport, String destination) {
        this.canary = true;
        return channel(transport, destination);
    }

    /**
     * @param work does the work.
     * @return this.
     */
    public WorkerBuilder handler(JobHandler work) {
        this.handler = work;
        return this;
    }

    /**
     * @param work gets copies of jobs that others work on. Its answers go nowhere and {@link Job#once} is refused. Copies are
     *             ignored unless this is set.
     * @return this.
     */
    public WorkerBuilder shadowHandler(JobHandler work) {
        this.shadowHandler = work;
        return this;
    }

    /**
     * Only for programs that run workers written in the UI, as this project's own runtimes do: registers as such a version
     * instead of as a worker of its own.
     *
     * @param versionId the version.
     * @return this.
     */
    public WorkerBuilder managedVersion(UUID versionId) {
        this.managedVersion = versionId;
        return this;
    }

    /**
     * Registers the worker and starts taking jobs.
     *
     * @return the running worker.
     * @throws RefusedException when the orchestrator does not accept it, for example because another version serves the job type.
     */
    public JobWorker open() {
        Objects.requireNonNull(handler, "set a handler first");
        return client.open(this);
    }

    RegisterRequest toRequest(String workerId, ZeebeOrch.Settings settings) {
        return new RegisterRequest(workerId, settings.environment(), settings.tenantId(), List.of(new RegisterRequest.JobTypeBinding(jobType, headerMatchers)), channel, settings.capabilities(), canary, null,
                settings.metadata());
    }

    int concurrency() {
        return concurrency;
    }

    UUID managedVersion() {
        return managedVersion;
    }

    JobHandler handler() {
        return handler;
    }

    JobHandler shadowHandler() {
        return shadowHandler;
    }
}
