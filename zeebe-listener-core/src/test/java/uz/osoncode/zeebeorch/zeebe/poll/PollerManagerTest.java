package uz.osoncode.zeebeorch.zeebe.poll;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.ledger.model.JobRef;
import uz.osoncode.zeebeorch.ledger.model.OfferedJob;
import uz.osoncode.zeebeorch.transport.envelope.JobDetails;
import uz.osoncode.zeebeorch.transport.envelope.JobKind;
import uz.osoncode.zeebeorch.zeebe.job.JobSink;
import uz.osoncode.zeebeorch.zeebe.job.JobSource;
import uz.osoncode.zeebeorch.zeebe.job.PollKey;
import uz.osoncode.zeebeorch.zeebe.job.PollSpec;

class PollerManagerTest {

    private static final PollKey KEY = new PollKey("e", "t", "charge");
    private static final PollSpec SPEC = new PollSpec(Duration.ofMinutes(10), List.of(), false);

    /** Answers a poll when a job is put in, or after a short wait. */
    private static final class FakeSource implements JobSource {
        private final BlockingQueue<OfferedJob> jobs = new LinkedBlockingQueue<>();
        private final AtomicInteger polls = new AtomicInteger();
        private final AtomicInteger running = new AtomicInteger();
        private final Queue<OfferedJob> handedBack = new ConcurrentLinkedQueue<>();
        private volatile int lastMax;

        @Override
        public List<OfferedJob> poll(PollKey key, PollSpec spec, int max) {
            lastMax = max;
            polls.incrementAndGet();
            running.incrementAndGet();
            try {
                OfferedJob job = jobs.poll(200, TimeUnit.MILLISECONDS);
                return job == null ? List.of() : List.of(job);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            } finally {
                running.decrementAndGet();
            }
        }

        @Override
        public AutoCloseable stream(PollKey key, PollSpec spec, Consumer<OfferedJob> onJob, Runnable onEnd) {
            return () -> { };
        }

        @Override
        public void handBack(OfferedJob job, String reason, Duration pause) {
            handedBack.add(job);
        }

        @Override
        public void raiseIncident(OfferedJob job, String reason) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class FakeSink implements JobSink {
        private final Queue<OfferedJob> accepted = new ConcurrentLinkedQueue<>();
        private final AtomicLong backlog = new AtomicLong();
        private volatile boolean broken;

        @Override
        public void accept(PollKey key, OfferedJob job) {
            if (broken) {
                throw new IllegalStateException("database down");
            }
            accepted.add(job);
        }

        @Override
        public long backlog(PollKey key) {
            return backlog.get();
        }
    }

    private final FakeSource source = new FakeSource();
    private final FakeSink sink = new FakeSink();
    private final PollerManager manager = new PollerManager(environment -> source, sink, new PollerSettings(10, 4, 5, Duration.ofMillis(10), Duration.ofSeconds(1)));

    @AfterEach
    void close() {
        manager.close();
    }

    @Test
    void shouldRunOnePoller_howeverManyUsersNeedIt() throws Exception {
        for (int user = 0; user < 5; user++) {
            manager.acquire(KEY, "user-" + user, SPEC);
        }
        await(() -> source.running.get() == 1);

        Thread.sleep(100);
        assertThat(source.running).hasValue(1);
        assertThat(manager.active()).containsExactly(KEY);
    }

    @Test
    void shouldStopThePoller_onlyWhenTheLastUserLeaves() {
        manager.acquire(KEY, "a", SPEC);
        manager.acquire(KEY, "b", SPEC);

        manager.release(KEY, "a");
        assertThat(manager.active()).containsExactly(KEY);

        manager.release(KEY, "b");
        assertThat(manager.active()).isEmpty();
        await(() -> source.running.get() == 0);
    }

    @Test
    void shouldIgnoreARepeatedRelease_andARepeatedAcquire() {
        manager.acquire(KEY, "a", SPEC);
        manager.acquire(KEY, "a", SPEC);
        manager.acquire(KEY, "b", SPEC);
        manager.release(KEY, "a");
        manager.release(KEY, "a");
        manager.release(KEY, "never-there");

        assertThat(manager.users(KEY)).containsExactly("b");
        manager.release(KEY, "b");
        manager.release(KEY, "b");
        assertThat(manager.active()).isEmpty();
    }

    @Test
    void shouldStartAgain_whenAUserReturns() {
        manager.acquire(KEY, "a", SPEC);
        manager.release(KEY, "a");
        manager.acquire(KEY, "a", SPEC);
        source.jobs.add(job(1));
        source.jobs.add(job(2));

        await(() -> sink.accepted.size() + source.handedBack.size() == 2);
        assertThat(sink.accepted).isNotEmpty();
    }

    @Test
    void shouldHandBackJobs_thatArriveAfterTheStop() {
        manager.acquire(KEY, "a", SPEC);
        await(() -> source.running.get() == 1);
        manager.release(KEY, "a");
        source.jobs.add(job(1));

        await(() -> source.handedBack.size() == 1);
        assertThat(sink.accepted).isEmpty();
    }

    @Test
    void shouldHandBackAJob_thatCouldNotBeStored() {
        sink.broken = true;
        manager.acquire(KEY, "a", SPEC);
        source.jobs.add(job(1));

        await(() -> source.handedBack.size() == 1);
    }

    @Test
    void shouldPauseAtTheHighMark_andResumeAtTheLowMark() throws Exception {
        sink.backlog.set(10);
        manager.acquire(KEY, "a", SPEC);
        await(() -> manager.paused().contains(KEY));
        assertThat(source.polls).hasValue(0);

        sink.backlog.set(5);
        Thread.sleep(100);
        assertThat(source.polls).hasValue(0);

        sink.backlog.set(4);
        await(() -> source.polls.get() > 0);
        assertThat(manager.paused()).isEmpty();
    }

    @Test
    void shouldNeverAskForMoreThanFits() {
        sink.backlog.set(8);
        manager.acquire(KEY, "a", SPEC);

        await(() -> source.lastMax > 0);
        assertThat(source.lastMax).isEqualTo(2);
    }

    private static OfferedJob job(long key) {
        JobDetails details = new JobDetails(JobKind.BPMN_ELEMENT, null, 1, null, "p", 1, 1, "e", 1, 3, 0, List.of(), null, null, null, List.of());
        return new OfferedJob(new JobRef("e", key), "t", "charge", "token", Instant.now(), details, Map.of(), Map.of());
    }

    private static void await(BooleanSupplier condition) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("gave up waiting").isLessThan(end);
            Thread.onSpinWait();
        }
    }
}
