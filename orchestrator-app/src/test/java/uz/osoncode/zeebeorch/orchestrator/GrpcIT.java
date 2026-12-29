package uz.osoncode.zeebeorch.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.grpc.ClientInterceptor;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.protobuf.StatusProto;
import io.grpc.stub.MetadataUtils;
import java.text.MessageFormat;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.assertj.core.api.ThrowableAssert;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.grpc.v1.LeasesGrpc;
import uz.osoncode.zeebeorch.grpc.v1.WorkerProto;
import uz.osoncode.zeebeorch.grpc.v1.WorkersGrpc;
import uz.osoncode.zeebeorch.orchestrator.support.Orchestrator;
import uz.osoncode.zeebeorch.orchestrator.support.Scenario;
import uz.osoncode.zeebeorch.transport.adapter.ConsumerAdapter;
import uz.osoncode.zeebeorch.transport.adapter.Destination;
import uz.osoncode.zeebeorch.transport.adapter.TransportRegistry;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;
import uz.osoncode.zeebeorch.transport.envelope.EnvelopeCodec;
import uz.osoncode.zeebeorch.transport.envelope.JobEnvelope;

/** The worker calls over gRPC, with jobs from a real Camunda. */
class GrpcIT {

    private static final Metadata.Key<String> AUTHORIZATION = Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);

    private static ManagedChannel channel;

    private final Scenario scenario = new Scenario();
    private final String token = Orchestrator.admin().createToken("WORKER");

    @BeforeAll
    static void connect() {
        Orchestrator.start();
        channel = ManagedChannelBuilder.forAddress("localhost", Orchestrator.grpcPort()).usePlaintext().build();
    }

    @AfterAll
    static void disconnect() {
        channel.shutdownNow();
    }

    @Test
    void shouldFinishTheProcess_whenAWorkerUsesGrpcForEverything() throws Exception {
        String worker = scenario.jobType();
        WorkerProto.RegisterResponse registered = workers(token).register(registration(worker));
        try (GrpcWorker consumer = new GrpcWorker(worker, registered.getSubscriptions(0))) {
            assertThat(workers(token).heartbeat(WorkerProto.WorkerHeartbeatRequest.newBuilder().setWorkerId(worker).setOwnerEpoch(registered.getOwnerEpoch()).build()).getDesiredState())
                    .isEqualTo(WorkerProto.DesiredState.DESIRED_STATE_RUNNING);
            long instance = scenario.start(Map.of("amount", 9_007_199_254_740_993L));
            JobEnvelope job = consumer.next();
            WorkerProto.Lease lease = lease(worker, job);
            String id = job.dispatchId().toString();

            assertThat(leases(token).heartbeat(WorkerProto.LeaseHeartbeatRequest.newBuilder().setDispatchId(id).setLease(lease).build()).getLeaseExpiresAt().getSeconds()).isGreaterThan(Instant.now().getEpochSecond());
            WorkerProto.BeginStepRequest begin = WorkerProto.BeginStepRequest.newBuilder().setDispatchId(id).setLease(lease).setStep("charge").setBeginToken("first").build();
            assertThat(leases(token).beginStep(begin).getStatus()).isEqualTo(WorkerProto.BeginStepResponse.Status.STATUS_PROCEED);
            leases(token).finishStep(WorkerProto.FinishStepRequest.newBuilder().setDispatchId(id).setLease(lease).setStep("charge").setResultJson("{\"receipt\":\"r-1\"}").build());
            WorkerProto.BeginStepResponse again = leases(token).beginStep(begin.toBuilder().setBeginToken("second").build());
            leases(token).changeJob(WorkerProto.ChangeJobRequest.newBuilder().setDispatchId(id).setLease(lease).setRetries(7).build());
            WorkerProto.CompleteRequest answer = WorkerProto.CompleteRequest.newBuilder().setDispatchId(id).setLease(lease).setVariablesJson("{\"charged\":9007199254740993}").build();

            assertThat(again.getStatus()).isEqualTo(WorkerProto.BeginStepResponse.Status.STATUS_ALREADY_DONE);
            assertThat(again.getResultJson()).isEqualTo("{\"receipt\":\"r-1\"}");
            assertThat(leases(token).complete(answer).getRepeatedAnswer()).isFalse();
            assertThat(leases(token).complete(answer).getRepeatedAnswer()).isTrue();
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(scenario.completedElements(instance)).contains("task", "end"));
            assertThat(workers(token).leave(WorkerProto.LeaveRequest.newBuilder().setWorkerId(worker).build()).getDesiredState()).isNotEqualTo(WorkerProto.DesiredState.DESIRED_STATE_RUNNING);
        }
    }

    @Test
    void shouldSayWhy_whenACallIsRefused() {
        WorkerProto.LeaseHeartbeatRequest unknown = WorkerProto.LeaseHeartbeatRequest.newBuilder().setDispatchId(UUID.randomUUID().toString())
                .setLease(WorkerProto.Lease.newBuilder().setWorkerId("w").setClaimId("c").setLeaseToken("t").setFencingEpoch(1)).build();

        assertRefused(() -> leases(token).heartbeat(unknown), Status.Code.NOT_FOUND, "NOT_FOUND");
        assertRefused(() -> leases(token).heartbeat(unknown.toBuilder().setDispatchId("x").build()), Status.Code.INVALID_ARGUMENT, "INVALID_REQUEST");
        assertRefused(() -> leases(token).heartbeat(unknown.toBuilder().clearLease().build()), Status.Code.INVALID_ARGUMENT, "INVALID_REQUEST");
        assertRefused(() -> workers(token).register(registration("no spaces allowed")), Status.Code.INVALID_ARGUMENT, "INVALID_REQUEST");
        assertRefused(() -> workers(Orchestrator.admin().createToken("VIEWER")).register(registration("viewer")), Status.Code.PERMISSION_DENIED, "DENY_GRANT");
        assertRefused(() -> workers("zo_wrong").register(registration("w")), Status.Code.UNAUTHENTICATED, "UNAUTHENTICATED");
        assertRefused(() -> WorkersGrpc.newBlockingStub(channel).register(registration("w")), Status.Code.UNAUTHENTICATED, "UNAUTHENTICATED");
    }

    private static void assertRefused(ThrowableAssert.ThrowingCallable call, Status.Code status, String reason) {
        assertThatThrownBy(call).isInstanceOfSatisfying(StatusRuntimeException.class, refusal -> {
            assertThat(refusal.getStatus().getCode()).isEqualTo(status);
            assertThat(StatusProto.fromThrowable(refusal).getDetails(0).toString()).contains(reason);
        });
    }

    private WorkerProto.RegisterRequest registration(String workerId) {
        return WorkerProto.RegisterRequest.newBuilder().setWorkerId(workerId).setEnvironment("default").setTenantId("<default>")
                .addJobTypes(WorkerProto.RegisterRequest.JobTypeBinding.newBuilder().setJobType(scenario.jobType())).build();
    }

    private static WorkerProto.Lease lease(String worker, JobEnvelope job) {
        return WorkerProto.Lease.newBuilder().setWorkerId(worker).setClaimId("claim-1").setLeaseToken(job.leaseToken()).setFencingEpoch(job.fencingEpoch()).build();
    }

    private static WorkersGrpc.WorkersBlockingStub workers(String token) {
        return WorkersGrpc.newBlockingStub(channel).withInterceptors(signIn(token));
    }

    private static LeasesGrpc.LeasesBlockingStub leases(String token) {
        return LeasesGrpc.newBlockingStub(channel).withInterceptors(signIn(token));
    }

    private static ClientInterceptor signIn(String token) {
        Metadata headers = new Metadata();
        headers.put(AUTHORIZATION, MessageFormat.format("Bearer {0}", token));
        return MetadataUtils.newAttachHeadersInterceptor(headers);
    }

    /** Receives messages from Redis. */
    private static final class GrpcWorker implements AutoCloseable {

        private final BlockingQueue<JobEnvelope> received = new LinkedBlockingQueue<>();
        private final ConsumerAdapter consumer = TransportRegistry.discover().get("redis").createConsumer(new TransportSettings(Orchestrator.redisUri(), Map.of()));

        GrpcWorker(String id, WorkerProto.RegisterResponse.Subscription channel) {
            consumer.subscribe(new Destination(channel.getDestination(), channel.getConsumerGroup()), id, 1, (message, confirm) -> {
                received.add(new EnvelopeCodec().decode(message.body()));
                confirm.run();
            });
        }

        JobEnvelope next() throws InterruptedException {
            return Objects.requireNonNull(received.poll(30, TimeUnit.SECONDS), "no job arrived");
        }

        @Override
        public void close() {
            consumer.close();
        }
    }
}
