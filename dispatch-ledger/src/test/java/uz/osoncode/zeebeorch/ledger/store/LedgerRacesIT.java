package uz.osoncode.zeebeorch.ledger.store;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.osoncode.zeebeorch.ledger.store.LedgerFixture.DONE;
import static uz.osoncode.zeebeorch.ledger.store.LedgerFixture.OTHER;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uz.osoncode.zeebeorch.ledger.enums.AnswerResult;
import uz.osoncode.zeebeorch.ledger.enums.ClaimResult;
import uz.osoncode.zeebeorch.ledger.enums.DispatchState;
import uz.osoncode.zeebeorch.ledger.enums.HoldDecision;
import uz.osoncode.zeebeorch.ledger.enums.OfferResult;
import uz.osoncode.zeebeorch.ledger.enums.RerunPolicy;
import uz.osoncode.zeebeorch.ledger.enums.SettleOutcome;
import uz.osoncode.zeebeorch.ledger.model.DispatchPlan;
import uz.osoncode.zeebeorch.ledger.model.JobRef;
import uz.osoncode.zeebeorch.ledger.model.LeaseRef;
import uz.osoncode.zeebeorch.ledger.model.OutboxMessage;
import uz.osoncode.zeebeorch.ledger.model.SettleTask;

/** Every race that could run a job twice, repeated often enough to hit both orders. */
class LedgerRacesIT {

    private static final int ROUNDS = 60;

    private static LedgerFixture db;
    private static ExecutorService threads;

    @BeforeAll
    static void open() {
        db = new LedgerFixture("ledger_races");
        threads = Executors.newVirtualThreadPerTaskExecutor();
    }

    @AfterAll
    static void close() {
        threads.close();
        db.close();
    }

    @Test
    void shouldAcceptExactlyOneClaim_whenManyWorkersGetTheSameMessage() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            LeaseRef lease = db.dispatched(db.newJob(), RerunPolicy.HOLD, "any");
            List<ClaimResult> results = together(8, worker -> db.ledger.claim(new LeaseRef(lease.dispatchId(), lease.leaseToken(), lease.fencingEpoch(), "w1", "delivery-" + worker)).result());

            assertThat(Collections.frequency(results, ClaimResult.HELD_BY_CALLER)).isEqualTo(1);
            assertThat(Collections.frequency(results, ClaimResult.HELD_BY_OTHER)).isEqualTo(7);
        }
    }

    @Test
    void shouldStartOneRun_whenManyReplicasReceiveTheSameJob() throws Exception {
        DispatchPlan plan = db.plan(RerunPolicy.HOLD);
        for (int round = 0; round < ROUNDS; round++) {
            JobRef job = db.newJob();
            List<OfferResult> results = together(6, replica -> db.ledger.offer(db.offered(job, "n" + replica), plan).result());

            assertThat(Collections.frequency(results, OfferResult.DISPATCHED)).isEqualTo(1);
            assertThat(db.ledger.runsOf(job)).hasSize(1);
        }
    }

    @Test
    void shouldStoreOneAnswer_whenDifferentAnswersArriveTogether() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
            List<AnswerResult> results = together(6, n -> db.ledger.answer(lease, n % 2 == 0 ? DONE : OTHER));

            assertThat(Collections.frequency(results, AnswerResult.ACCEPTED)).isEqualTo(1);
            assertThat(Collections.frequency(results, AnswerResult.ALREADY_SETTLED)).isEqualTo(3);
            assertThat(db.commands(lease.dispatchId())).hasSize(1);
        }
    }

    @Test
    void shouldLetEitherTheAnswerOrTheEvictionWin_butNeverBoth() throws Exception {
        int answered = 0;
        for (int round = 0; round < ROUNDS; round++) {
            String worker = "evictee-" + round;
            LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.RERUN, worker);
            List<Object> results = together(2, n -> n == 0 ? db.ledger.answer(lease, DONE) : db.recovery.evict(worker));

            boolean accepted = results.get(0) == AnswerResult.ACCEPTED;
            answered += accepted ? 1 : 0;
            assertThat(db.state(lease.dispatchId())).isEqualTo(accepted ? DispatchState.SETTLING : DispatchState.LOST);
            assertThat(db.commands(lease.dispatchId())).containsExactly(accepted ? "COMPLETE:PENDING" : "HAND_BACK:PENDING");
        }
        System.out.println("answer won " + answered + " of " + ROUNDS);
    }

    @Test
    void shouldDeliverTheAnswerWithTheNewestLease_whenItArrivesWithANewOffer() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            JobRef job = db.newJob();
            LeaseRef lease = db.claimed(job, RerunPolicy.HOLD, "w1");
            together(2, n -> n == 0 ? db.ledger.answer(lease, DONE) : db.offer(job, "native-2", RerunPolicy.HOLD));

            assertThat(db.settle(lease.dispatchId(), SettleOutcome.ACCEPTED)).singleElement().extracting("nativeLeaseToken").isEqualTo("native-2");
            assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.COMPLETED);
            assertThat(db.ledger.runsOf(job)).hasSize(1);
        }
    }

    @Test
    void shouldNeverDispatchOnAnOldRoute_whenADrainCommitsFirst() throws Exception {
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(db.dataSource));
        for (int round = 0; round < ROUNDS; round++) {
            JobRef job = db.newJob();
            DispatchPlan plan = db.plan(RerunPolicy.HOLD);
            List<Object> results = together(2, n -> n == 0 ? db.ledger.offer(db.offered(job, "n"), plan).result()
                    : transaction.execute(tx -> {
                        db.jdbc.sql("UPDATE route SET route_version = route_version + 1 WHERE id = ?").param(db.route).update();
                        // what the drain sees: every run that got in before it
                        return db.ledger.runsOf(job).size();
                    }));

            assertThat(results.get(0)).isEqualTo((Integer) results.get(1) == 1 ? OfferResult.DISPATCHED : OfferResult.ROUTE_CHANGED);
        }
    }

    @Test
    void shouldHandEachMessageToOneReplica_andOfferItAgainAfterACrash() throws Exception {
        List<UUID> runs = IntStream.range(0, 200).mapToObj(n -> db.offer(db.newJob(), "n", RerunPolicy.HOLD).dispatchId()).toList();

        List<List<OutboxMessage>> taken = together(4, replica -> {
            List<OutboxMessage> mine = new ArrayList<>();
            for (List<OutboxMessage> batch = db.outbox.take(20, Duration.ofMinutes(1), Set.of()); !batch.isEmpty(); batch = db.outbox.take(20, Duration.ofMinutes(1), Set.of())) {
                mine.addAll(batch);
            }
            return mine;
        });
        List<UUID> ids = taken.stream().flatMap(List::stream).map(OutboxMessage::dispatchId).filter(runs::contains).toList();
        assertThat(ids).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(runs);

        // no replica confirmed anything, as after a crash between commit and publish
        db.jdbc.sql("UPDATE dispatch_outbox SET next_attempt_at = now()").update();
        assertThat(db.outbox.take(10_000, Duration.ofMinutes(1), Set.of()).stream().map(OutboxMessage::dispatchId)).containsAll(runs);
    }

    // ---- while Zeebe offers a job again, other changes of its run neither fail nor wait for ever

    @Test
    void shouldNotBlockAnOffer_whenZeebeAcceptsTheAnswer() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            JobRef job = db.newJob();
            LeaseRef lease = db.claimed(job, RerunPolicy.HOLD, "w1");
            db.ledger.answer(lease, DONE);
            SettleTask task = db.settle.take(1000, Duration.ofMinutes(1), Set.of()).stream().filter(due -> due.dispatchId().equals(lease.dispatchId())).findFirst().orElseThrow();

            whileOfferedAgain(job, () -> db.settle.finish(task, SettleOutcome.ACCEPTED, null, Duration.ZERO));

            assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.COMPLETED);
        }
    }

    @Test
    void shouldDropAnOldRequest_whenTheNextRunStartsWhileItIsSent() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            JobRef job = db.newJob();
            LeaseRef lease = db.claimed(job, RerunPolicy.HOLD, "w1");
            db.loseWorker(lease.dispatchId());
            db.settle(lease.dispatchId(), SettleOutcome.ACCEPTED);
            db.recovery.decide(lease.dispatchId(), HoldDecision.RERUN, Map.of(), "anna");
            SettleTask reopening = db.send(lease.dispatchId()).getFirst();

            List<OfferResult> results = together(4, n -> {
                if (n == 0) {
                    db.settle.finish(reopening, SettleOutcome.UNAVAILABLE, null, Duration.ZERO);
                    return null;
                }
                return db.offer(job, "native-" + n, RerunPolicy.HOLD).result();
            });

            assertThat(results).containsOnlyOnce(OfferResult.DISPATCHED);

            assertThat(db.send(lease.dispatchId())).as("the new run must not lose its next incident").isEmpty();
        }
    }

    @Test
    void shouldNotBlockAnOffer_whenAWorkerIsEvicted() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            JobRef job = db.newJob();
            String worker = "offered-" + round;
            LeaseRef lease = db.claimed(job, RerunPolicy.HOLD, worker);

            whileOfferedAgain(job, () -> db.recovery.evict(worker));

            assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.HELD);
        }
    }

    @Test
    void shouldNotBlockAnOffer_whenAWorkerGivesUp() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            JobRef job = db.newJob();
            LeaseRef lease = db.claimed(job, RerunPolicy.HOLD, "w1");

            whileOfferedAgain(job, () -> db.recovery.abandon(lease, "no answer from the bank"));

            assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.HELD);
        }
    }

    @Test
    void shouldNotBlockAnOffer_whenASilentWorkerIsGivenUp() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            JobRef job = db.newJob();
            LeaseRef lease = db.claimed(job, RerunPolicy.HOLD, "w1");
            db.expire(lease.dispatchId(), "lease_expires_at");
            db.recovery.suspectSilent(1000);
            db.expire(lease.dispatchId(), "grace_deadline");

            whileOfferedAgain(job, () -> db.recovery.giveUpSilent(1000));

            assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.HELD);
        }
    }

    @Test
    void shouldNotBlockAnOffer_whenAnUnfinishedStepIsStartedAgain() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            JobRef job = db.newJob();
            LeaseRef lease = db.claimed(job, RerunPolicy.HOLD, "w1");
            db.effects.begin(lease, "charge", "a");

            whileOfferedAgain(job, () -> db.effects.begin(lease, "charge", "b"));

            assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.HELD);
        }
    }

    @Test
    void shouldNotBlockAnOffer_whenAJobIsClaimedAfterWaitingInVain() throws Exception {
        TransactionTemplate request = new TransactionTemplate(new DataSourceTransactionManager(db.dataSource));
        for (int round = 0; round < ROUNDS; round++) {
            JobRef job = db.newJob();
            LeaseRef lease = db.dispatched(job, RerunPolicy.HOLD, "w1");
            db.jdbc.sql("UPDATE job_fence SET unclaimed_attempts = 2 WHERE job_key = ?").param(job.jobKey()).update();

            whileOfferedAgain(job, () -> request.execute(tx -> db.ledger.claim(lease)));

            assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.CLAIMED);
            assertThat(db.jdbc.sql("SELECT unclaimed_attempts FROM job_fence WHERE job_key = ?").param(job.jobKey()).query(Integer.class).single()).isZero();
        }
    }

    @Test
    void shouldNotBlockAnOffer_whenNobodyClaimsTheJobInTime() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            JobRef job = db.newJob();
            LeaseRef lease = db.dispatched(job, RerunPolicy.HOLD, "w1");
            db.expire(lease.dispatchId(), "claim_deadline");

            whileOfferedAgain(job, () -> db.recovery.expireUnclaimed(1000));

            assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.EXPIRED);
        }
    }

    @Test
    void shouldExpireAJob_whileTheBrokerConfirmsItsMessage() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            LeaseRef lease = db.dispatched(db.newJob(), RerunPolicy.HOLD, "w1");
            OutboxMessage message = db.outbox.take(1000, Duration.ofMinutes(1), Set.of()).stream().filter(due -> lease.dispatchId().equals(due.dispatchId())).findFirst().orElseThrow();
            db.expire(lease.dispatchId(), "claim_deadline");

            together(2, n -> n == 0 ? db.recovery.expireUnclaimed(1000) : confirm(message));

            assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.EXPIRED);
        }
    }

    private static boolean confirm(OutboxMessage message) {
        db.outbox.published(message);
        return true;
    }

    /** Fails when either side fails, which is how PostgreSQL ends a deadlock. */
    private static void whileOfferedAgain(JobRef job, Runnable change) throws Exception {
        together(4, n -> {
            if (n == 0) {
                change.run();
                return null;
            }
            return db.ledger.attachToLiveRun(db.offered(job, "native-" + n));
        });
    }

    @FunctionalInterface
    private interface Step<T> {
        T run(int number) throws Exception;
    }

    /** Runs the step on several threads that all start at the same moment. */
    private static <T> List<T> together(int count, Step<T> step) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int number = i;
            Callable<T> task = () -> {
                start.await();
                return step.run(number);
            };
            futures.add(threads.submit(task));
        }
        start.countDown();
        List<T> results = new ArrayList<>();
        for (Future<T> future : futures) {
            results.add(future.get());
        }
        return results;
    }
}
