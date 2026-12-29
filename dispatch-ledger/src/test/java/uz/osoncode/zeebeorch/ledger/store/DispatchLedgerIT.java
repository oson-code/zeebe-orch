package uz.osoncode.zeebeorch.ledger.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uz.osoncode.zeebeorch.ledger.store.LedgerFixture.BROKEN;
import static uz.osoncode.zeebeorch.ledger.store.LedgerFixture.DONE;
import static uz.osoncode.zeebeorch.ledger.store.LedgerFixture.OTHER;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.ledger.enums.AnswerResult;
import uz.osoncode.zeebeorch.ledger.enums.ClaimResult;
import uz.osoncode.zeebeorch.ledger.enums.DispatchState;
import uz.osoncode.zeebeorch.ledger.enums.EffectResult;
import uz.osoncode.zeebeorch.ledger.enums.HoldDecision;
import uz.osoncode.zeebeorch.ledger.enums.OfferResult;
import uz.osoncode.zeebeorch.ledger.enums.RerunPolicy;
import uz.osoncode.zeebeorch.ledger.enums.SettleKind;
import uz.osoncode.zeebeorch.ledger.enums.SettleOutcome;
import uz.osoncode.zeebeorch.ledger.exception.HoldDecisionException;
import uz.osoncode.zeebeorch.ledger.model.DispatchPlan;
import uz.osoncode.zeebeorch.ledger.model.JobRef;
import uz.osoncode.zeebeorch.ledger.model.JobTypeRef;
import uz.osoncode.zeebeorch.ledger.model.LeaseRef;
import uz.osoncode.zeebeorch.ledger.model.LockRenewal;
import uz.osoncode.zeebeorch.ledger.model.Offer;
import uz.osoncode.zeebeorch.ledger.model.OutboxMessage;
import uz.osoncode.zeebeorch.ledger.model.SettleTask;
import uz.osoncode.zeebeorch.transport.envelope.JobEnvelope;

class DispatchLedgerIT {

    private static final Duration CHECK = Duration.ofSeconds(30);

    private static LedgerFixture db;

    @BeforeAll
    static void open() {
        db = new LedgerFixture("ledger_rules");
    }

    @AfterAll
    static void close() {
        db.close();
    }

    // ---- normal flow

    @Test
    void shouldCompleteAJob_throughEveryState() {
        JobRef job = db.newJob();
        LeaseRef lease = db.dispatched(job, RerunPolicy.HOLD, "w1");
        OutboxMessage message = db.outbox.take(1000, Duration.ofMinutes(1), Set.of()).stream().filter(m -> lease.dispatchId().equals(m.dispatchId())).findFirst().orElseThrow();
        db.outbox.published(message);
        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.PUBLISHED);

        assertThat(db.ledger.claim(lease).result()).isEqualTo(ClaimResult.HELD_BY_CALLER);
        assertThat(db.ledger.answer(lease, DONE)).isEqualTo(AnswerResult.ACCEPTED);
        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.SETTLING);
        db.settle(lease.dispatchId(), SettleOutcome.ACCEPTED);

        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.COMPLETED);
    }

    @Test
    void shouldNeverStoreTheRawToken_onceTheMessageIsPublished() {
        LeaseRef lease = db.dispatched(db.newJob(), RerunPolicy.HOLD, "w1");
        db.outbox.take(1000, Duration.ofMinutes(1), Set.of()).stream().filter(m -> lease.dispatchId().equals(m.dispatchId())).forEach(db.outbox::published);

        assertThat(db.jdbc.sql("SELECT count(*) FROM dispatch d WHERE d::text LIKE '%' || ? || '%'").param(lease.leaseToken()).query(Long.class).single()).isZero();
        assertThat(db.jdbc.sql("SELECT count(*) FROM dispatch_outbox o WHERE o::text LIKE '%' || ? || '%'").param(lease.leaseToken()).query(Long.class).single()).isZero();
    }

    @Test
    void shouldRefuseAnAnswer_withoutAClaim() {
        LeaseRef lease = db.dispatched(db.newJob(), RerunPolicy.HOLD, "w1");

        assertThat(db.ledger.answer(lease, DONE)).isEqualTo(AnswerResult.NOT_CLAIMED);
    }

    @Test
    void shouldGiveOneWorkerTheJob_andTellTheOtherToSkipIt() {
        LeaseRef first = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
        LeaseRef second = new LeaseRef(first.dispatchId(), first.leaseToken(), first.fencingEpoch(), "w2", "c2");

        assertThat(db.ledger.claim(second).result()).isEqualTo(ClaimResult.HELD_BY_OTHER);
        assertThat(db.ledger.answer(second, DONE)).isEqualTo(AnswerResult.STALE);
        assertThat(db.ledger.claim(first).result()).isEqualTo(ClaimResult.HELD_BY_CALLER);
    }

    @Test
    void shouldRunOnce_whenTheBrokerDeliversTheMessageToTheSameWorkerAgain() {
        LeaseRef first = db.claimed(db.newJob(), RerunPolicy.RERUN, "w1");
        LeaseRef redelivered = new LeaseRef(first.dispatchId(), first.leaseToken(), first.fencingEpoch(), "w1", "another-delivery");

        assertThat(db.ledger.claim(redelivered).result()).isEqualTo(ClaimResult.HELD_BY_OTHER);
        assertThat(db.ledger.answer(redelivered, DONE)).isEqualTo(AnswerResult.STALE);
        assertThat(db.ledger.answer(first, DONE)).isEqualTo(AnswerResult.ACCEPTED);
    }

    @Test
    void shouldRefuseAWrongToken_andAnUnknownRun() {
        LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");

        assertThat(db.ledger.answer(new LeaseRef(lease.dispatchId(), "guess", lease.fencingEpoch(), "w1", lease.claimId()), DONE)).isEqualTo(AnswerResult.STALE);
        assertThat(db.ledger.claim(new LeaseRef(UUID.randomUUID(), "guess", 1, "w1", "c")).result()).isEqualTo(ClaimResult.UNKNOWN);
        assertThat(db.ledger.answer(new LeaseRef(UUID.randomUUID(), "guess", 1, "w1", "c"), DONE)).isEqualTo(AnswerResult.UNKNOWN);
    }

    @Test
    void shouldAnswerARepeatTheSameWay_andRefuseADifferentAnswer() {
        LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
        db.ledger.answer(lease, DONE);

        assertThat(db.ledger.answer(lease, DONE)).isEqualTo(AnswerResult.REPEATED);
        assertThat(db.ledger.answer(lease, OTHER)).isEqualTo(AnswerResult.ALREADY_SETTLED);
        db.settle(lease.dispatchId(), SettleOutcome.ACCEPTED);
        assertThat(db.ledger.answer(lease, DONE)).isEqualTo(AnswerResult.REPEATED);
        assertThat(db.commands(lease.dispatchId())).containsExactly("COMPLETE:DONE");
    }

    // ---- Zeebe offers the job again

    @Test
    void shouldAttachToTheRunningJob_whenZeebeOffersItAgain() {
        JobRef job = db.newJob();
        LeaseRef lease = db.claimed(job, RerunPolicy.RERUN, "w1");

        assertThat(db.offer(job, "native-2", RerunPolicy.RERUN).result()).isEqualTo(OfferResult.ATTACHED);
        assertThat(db.ledger.attachToLiveRun(db.offered(job, "native-3"))).get().extracting("result").isEqualTo(OfferResult.ATTACHED);

        assertThat(db.ledger.runsOf(job)).containsExactly(lease.dispatchId());
        db.ledger.answer(lease, DONE);
        assertThat(db.settle(lease.dispatchId(), SettleOutcome.ACCEPTED)).singleElement().extracting("nativeLeaseToken").isEqualTo("native-3");
    }

    @Test
    void shouldDeliverTheStoredAnswer_whenZeebeRefusedItAndOffersTheJobAgain() {
        JobRef job = db.newJob();
        LeaseRef lease = db.claimed(job, RerunPolicy.RERUN, "w1");
        db.ledger.answer(lease, DONE);
        db.settle(lease.dispatchId(), SettleOutcome.NOT_ACTIVATED);
        assertThat(db.commands(lease.dispatchId())).containsExactly("COMPLETE:WAITING_ACTIVATION");

        assertThat(db.offer(job, "native-2", RerunPolicy.RERUN).result()).isEqualTo(OfferResult.ANSWER_REDELIVERED);
        assertThat(db.settle(lease.dispatchId(), SettleOutcome.ACCEPTED)).singleElement().extracting("nativeLeaseToken").isEqualTo("native-2");

        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.COMPLETED);
        assertThat(db.ledger.runsOf(job)).hasSize(1);
    }

    @Test
    void shouldStartTheNextRun_whenTheRetryIsOfferedBeforeTheFailureIsRecorded() {
        JobRef job = db.newJob();
        LeaseRef lease = db.claimed(job, RerunPolicy.HOLD, "w1");
        db.ledger.answer(lease, BROKEN);
        SettleTask sending = db.send(lease.dispatchId()).getFirst();

        Offer retry = db.offerWithRetries(job, "native-2", 2);
        db.settle.finish(sending, SettleOutcome.ACCEPTED, null, Duration.ZERO);

        assertThat(retry.result()).isEqualTo(OfferResult.DISPATCHED);
        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.FAILED);
        assertThat(db.state(retry.dispatchId())).isEqualTo(DispatchState.PENDING);
        assertThat(db.commands(lease.dispatchId())).containsExactly("FAIL:DONE");
    }

    @Test
    void shouldUseUpOneRetry_whenTheConfirmationOfAFailureGotLost() {
        JobRef job = db.newJob();
        LeaseRef lease = db.claimed(job, RerunPolicy.HOLD, "w1");
        db.ledger.answer(lease, BROKEN);
        db.settle(lease.dispatchId(), SettleOutcome.UNAVAILABLE);

        assertThat(db.offerWithRetries(job, "native-2", 2).result()).isEqualTo(OfferResult.DISPATCHED);

        assertThat(db.send(lease.dispatchId())).isEmpty();
        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.FAILED);
    }

    @Test
    void shouldGiveTheJobBack_whenAFailureThatKeepsTheRetriesIsAcceptedLate() {
        JobRef job = db.newJob();
        LeaseRef lease = db.claimed(job, RerunPolicy.HOLD, "w1");
        db.ledger.answer(lease, BROKEN);
        SettleTask sending = db.send(lease.dispatchId()).getFirst();

        db.offerWithRetries(job, "native-2", 3);
        assertThat(db.send(lease.dispatchId())).as("the command is already on its way").isEmpty();
        db.settle.finish(sending, SettleOutcome.ACCEPTED, null, Duration.ZERO);

        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.FAILED);
        assertThat(db.send(lease.dispatchId())).singleElement().satisfies(command -> {
            assertThat(command.kind()).isEqualTo(SettleKind.HAND_BACK);
            assertThat(command.nativeLeaseToken()).isEqualTo("native-2");
        });
        assertThat(db.offerWithRetries(job, "native-3", 3).result()).isEqualTo(OfferResult.DISPATCHED);
    }

    @Test
    void shouldSendTheAnswerAgainAtOnce_whenTheJobWasOfferedWhileZeebeRefusedIt() {
        JobRef job = db.newJob();
        LeaseRef lease = db.claimed(job, RerunPolicy.HOLD, "w1");
        db.ledger.answer(lease, DONE);
        SettleTask sending = db.send(lease.dispatchId()).getFirst();

        assertThat(db.offer(job, "native-2", RerunPolicy.HOLD).result()).isEqualTo(OfferResult.ANSWER_REDELIVERED);
        db.settle.finish(sending, SettleOutcome.NOT_ACTIVATED, "old lease", Duration.ZERO);

        assertThat(db.settle(lease.dispatchId(), SettleOutcome.ACCEPTED)).singleElement().extracting("nativeLeaseToken").isEqualTo("native-2");
        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.COMPLETED);
    }

    @Test
    void shouldKeepTryingToDeliver_whileZeebeIsUnreachable() {
        LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
        db.ledger.answer(lease, DONE);

        db.settle(lease.dispatchId(), SettleOutcome.UNAVAILABLE);
        db.settle(lease.dispatchId(), SettleOutcome.UNAVAILABLE);
        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.SETTLING);

        // the job being gone on a repeat means an earlier attempt got through
        db.settle(lease.dispatchId(), SettleOutcome.JOB_GONE);
        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.COMPLETED);
    }

    @Test
    void shouldHoldTheJob_whenZeebeRefusesTheAnswerItself() {
        LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.RERUN, "w1");
        db.ledger.answer(lease, DONE);

        db.settle(lease.dispatchId(), SettleOutcome.REJECTED);

        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.HELD);
        assertThat(db.commands(lease.dispatchId())).containsExactly("COMPLETE:DONE", "RAISE_INCIDENT:PENDING");
    }

    @Test
    void shouldAskForANewDecision_whenTheRouteChanged() {
        JobRef job = db.newJob();
        DispatchPlan outdated = db.plan(RerunPolicy.HOLD);
        db.jdbc.sql("UPDATE route SET route_version = route_version + 1 WHERE id = ?").param(db.route).update();

        assertThat(db.ledger.offer(db.offered(job, "n"), outdated).result()).isEqualTo(OfferResult.ROUTE_CHANGED);
        assertThat(db.ledger.runsOf(job)).isEmpty();
    }

    // ---- nobody claimed it

    @Test
    void shouldGiveBackAnUnclaimedJob_andQuarantineItAfterTooManyTries() {
        JobRef job = db.newJob();
        for (int attempt = 1; attempt <= 3; attempt++) {
            UUID run = db.offer(job, "n", RerunPolicy.HOLD).dispatchId();
            assertThat(db.envelope(run).attempt()).isEqualTo(attempt);
            db.expire(run, "claim_deadline");
            db.recovery.expireUnclaimed(1000);
            assertThat(db.state(run)).isEqualTo(DispatchState.EXPIRED);
            assertThat(db.commands(run)).containsExactly("HAND_BACK:PENDING");
        }

        UUID last = db.offer(job, "n", RerunPolicy.HOLD).dispatchId();

        assertThat(db.state(last)).isEqualTo(DispatchState.QUARANTINED);
        assertThat(db.commands(last)).containsExactly("RAISE_INCIDENT:PENDING");
        assertThat(db.offer(job, "n", RerunPolicy.HOLD).result()).isEqualTo(OfferResult.DISPATCHED);
    }

    @Test
    void shouldRefuseALateClaim_afterTheJobWasGivenBack() {
        LeaseRef lease = db.dispatched(db.newJob(), RerunPolicy.HOLD, "w1");
        db.expire(lease.dispatchId(), "claim_deadline");
        db.recovery.expireUnclaimed(1000);

        assertThat(db.ledger.claim(lease).result()).isEqualTo(ClaimResult.STALE);
    }

    // ---- the worker went silent

    @Test
    void shouldLetASilentWorkerComeBack_withinTheGracePeriod() {
        LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
        db.expire(lease.dispatchId(), "lease_expires_at");
        db.recovery.suspectSilent(1000);
        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.SUSPECT);

        assertThat(db.ledger.answer(lease, DONE)).isEqualTo(AnswerResult.ACCEPTED);
    }

    @Test
    void shouldHoldTheJob_whenItsWorkerIsLost_andKeepTheLateAnswerAsEvidence() {
        JobRef job = db.newJob();
        LeaseRef lease = db.claimed(job, RerunPolicy.HOLD, "w1");
        db.loseWorker(lease.dispatchId());

        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.HELD);
        assertThat(db.commands(lease.dispatchId())).containsExactly("RAISE_INCIDENT:PENDING");
        assertThat(db.offer(job, "native-2", RerunPolicy.HOLD).result()).isEqualTo(OfferResult.ATTACHED);
        assertThat(db.ledger.answer(lease, DONE)).isEqualTo(AnswerResult.STALE);
        assertThat(db.jdbc.sql("SELECT late_result ->> 'type' FROM dispatch WHERE id = ?").param(lease.dispatchId()).query(String.class).single()).isEqualTo("COMPLETE");
    }

    @Test
    void shouldRunAgain_onlyWhenTheJobTypeIsMarkedSafe() {
        JobRef job = db.newJob();
        LeaseRef lease = db.claimed(job, RerunPolicy.RERUN, "w1");
        db.loseWorker(lease.dispatchId());

        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.LOST);
        assertThat(db.commands(lease.dispatchId())).containsExactly("HAND_BACK:PENDING");
        JobEnvelope again = db.envelope(db.offer(job, "native-2", RerunPolicy.RERUN).dispatchId());
        assertThat(again.attempt()).isEqualTo(2);
        assertThat(again.fencingEpoch()).isGreaterThan(lease.fencingEpoch());
        assertThat(again.idempotencyKey()).isEqualTo(DispatchLedger.idempotencyKey(job));
    }

    @Test
    void shouldHoldTheJob_whenItsWorkerDoesNotKnowWhatHappened() {
        LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
        LeaseRef safe = db.claimed(db.newJob(), RerunPolicy.RERUN, "w1");

        assertThat(db.recovery.abandon(lease, "the payment call got no answer")).isTrue();
        assertThat(db.recovery.abandon(safe, "killed")).isTrue();

        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.HELD);
        assertThat(db.state(safe.dispatchId())).isEqualTo(DispatchState.LOST);
        assertThat(db.recovery.abandon(lease, "again")).as("the lease ended with the first call").isFalse();
    }

    @Test
    void shouldRejectAStaleLease_afterEviction() {
        LeaseRef held = db.claimed(db.newJob(), RerunPolicy.HOLD, "evicted");
        LeaseRef safe = db.claimed(db.newJob(), RerunPolicy.RERUN, "evicted");
        LeaseRef other = db.claimed(db.newJob(), RerunPolicy.HOLD, "bystander");

        assertThat(db.recovery.evict("evicted")).containsExactlyInAnyOrder(held.dispatchId(), safe.dispatchId());

        assertThat(db.ledger.answer(held, DONE)).isEqualTo(AnswerResult.STALE);
        assertThat(db.ledger.answer(safe, DONE)).isEqualTo(AnswerResult.STALE);
        assertThat(db.ledger.claim(held).result()).isEqualTo(ClaimResult.STALE);
        assertThat(db.state(held.dispatchId())).isEqualTo(DispatchState.HELD);
        assertThat(db.state(safe.dispatchId())).isEqualTo(DispatchState.LOST);
        assertThat(db.ledger.answer(other, DONE)).isEqualTo(AnswerResult.ACCEPTED);
    }

    // ---- a person decides

    @Test
    void shouldFinishAHeldJobByHand_withoutRunningItAgain() {
        JobRef job = db.newJob();
        LeaseRef lease = heldWithIncident(job);

        db.recovery.decide(lease.dispatchId(), HoldDecision.COMPLETE, Map.of("variables", Map.of("ok", true)), "anna");
        assertThat(db.settle(lease.dispatchId(), SettleOutcome.ACCEPTED)).singleElement().extracting("kind").hasToString("REOPEN");
        assertThat(db.offer(job, "native-9", RerunPolicy.HOLD).result()).isEqualTo(OfferResult.ANSWER_REDELIVERED);
        assertThat(db.settle(lease.dispatchId(), SettleOutcome.ACCEPTED)).singleElement().extracting("kind").hasToString("COMPLETE");

        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.COMPLETED);
        assertThat(db.ledger.runsOf(job)).hasSize(1);
    }

    @Test
    void shouldResolveTheIncident_whenAPersonDecidedWhileItWasBeingRaised() {
        JobRef job = db.newJob();
        LeaseRef lease = db.claimed(job, RerunPolicy.HOLD, "w1");
        db.loseWorker(lease.dispatchId());
        SettleTask raising = db.send(lease.dispatchId()).getFirst();

        db.recovery.decide(lease.dispatchId(), HoldDecision.COMPLETE, Map.of("variables", Map.of()), "anna");
        db.settle.finish(raising, SettleOutcome.ACCEPTED, null, Duration.ZERO);

        assertThat(db.commands(lease.dispatchId())).containsExactlyInAnyOrder("RAISE_INCIDENT:DONE", "COMPLETE:PENDING", "REOPEN:PENDING");
    }

    @Test
    void shouldKeepTheRun_untilZeebeKnowsThatAPersonFailedIt() {
        JobRef job = db.newJob();
        LeaseRef lease = db.claimed(job, RerunPolicy.HOLD, "w1");
        db.loseWorker(lease.dispatchId());

        db.recovery.decide(lease.dispatchId(), HoldDecision.FAIL, Map.of(), "anna");

        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.SETTLING);
        assertThat(db.offer(job, "native-2", RerunPolicy.HOLD).result()).as("the lock ended first").isNotEqualTo(OfferResult.DISPATCHED);
        SettleTask failing = db.settle(lease.dispatchId(), SettleOutcome.ACCEPTED).getFirst();
        assertThat(failing.kind()).isEqualTo(SettleKind.FAIL);
        assertThat(failing.payload()).containsEntry("retries", 0).containsKey("errorMessage");
        assertThat(failing.nativeLeaseToken()).isEqualTo("native-2");
        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.FAILED);
    }

    @Test
    void shouldLeaveTheIncident_whenAPersonFailedTheJobWhileItWasBeingRaised() {
        LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
        db.loseWorker(lease.dispatchId());
        SettleTask raising = db.send(lease.dispatchId()).getFirst();

        db.recovery.decide(lease.dispatchId(), HoldDecision.FAIL, Map.of(), "anna");
        db.settle.finish(raising, SettleOutcome.ACCEPTED, null, Duration.ZERO);
        db.settle(lease.dispatchId(), SettleOutcome.ACCEPTED);

        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.FAILED);
        assertThat(db.commands(lease.dispatchId())).as("nothing reopens the job").containsExactlyInAnyOrder("RAISE_INCIDENT:DONE", "FAIL:DONE");
    }

    @Test
    void shouldAlsoReopen_whenNobodyKnowsWhetherTheIncidentWasRaised() {
        LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
        db.loseWorker(lease.dispatchId());
        db.settle(lease.dispatchId(), SettleOutcome.UNAVAILABLE);

        db.recovery.decide(lease.dispatchId(), HoldDecision.RERUN, Map.of(), "anna");

        assertThat(db.commands(lease.dispatchId())).contains("HAND_BACK:PENDING", "REOPEN:PENDING");
    }

    @Test
    void shouldNotResolveALaterIncident_withARequestOfAnEarlierRun() {
        JobRef job = db.newJob();
        LeaseRef first = heldWithIncident(job);
        db.recovery.decide(first.dispatchId(), HoldDecision.RERUN, Map.of(), "anna");
        db.settle(first.dispatchId(), SettleOutcome.UNAVAILABLE);

        assertThat(db.offer(job, "native-2", RerunPolicy.HOLD).result()).isEqualTo(OfferResult.DISPATCHED);

        assertThat(db.send(first.dispatchId())).isEmpty();
        assertThat(db.commands(first.dispatchId())).allMatch(command -> command.endsWith(":DONE"));
    }

    @Test
    void shouldIgnoreALateReply_whenTheNextRunHasStarted() {
        JobRef job = db.newJob();
        LeaseRef first = db.claimed(job, RerunPolicy.HOLD, "w1");
        db.loseWorker(first.dispatchId());
        SettleTask raising = db.send(first.dispatchId()).getFirst();
        db.recovery.decide(first.dispatchId(), HoldDecision.RERUN, Map.of(), "anna");
        db.offer(job, "native-2", RerunPolicy.HOLD);

        db.settle.finish(raising, SettleOutcome.ACCEPTED, null, Duration.ZERO);

        assertThat(db.commands(first.dispatchId())).allMatch(command -> command.endsWith(":DONE"));
    }

    @Test
    void shouldRaiseAnotherIncident_whenTheAnswerOfAPersonIsRefused() {
        JobRef job = db.newJob();
        LeaseRef lease = heldWithIncident(job);
        db.recovery.decide(lease.dispatchId(), HoldDecision.COMPLETE, Map.of("variables", Map.of()), "anna");
        db.offer(job, "native-2", RerunPolicy.HOLD);
        db.settle(lease.dispatchId(), SettleOutcome.REJECTED);
        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.HELD);

        // Zeebe offers the job before it hears of the new incident. Nobody approved a second run.
        assertThat(db.offer(job, "native-3", RerunPolicy.HOLD).result()).isNotEqualTo(OfferResult.DISPATCHED);
        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.HELD);
    }

    @Test
    void shouldRunAHeldJobAgain_whenAPersonApproves() {
        JobRef job = db.newJob();
        LeaseRef lease = heldWithIncident(job);

        db.recovery.decide(lease.dispatchId(), HoldDecision.RERUN, Map.of(), "anna");

        assertThat(db.settle(lease.dispatchId(), SettleOutcome.ACCEPTED)).singleElement().extracting("kind").hasToString("REOPEN");
        assertThat(db.offer(job, "native-9", RerunPolicy.HOLD).result()).isEqualTo(OfferResult.DISPATCHED);
        assertThatThrownBy(() -> db.recovery.decide(lease.dispatchId(), HoldDecision.FAIL, Map.of(), "bob")).isInstanceOf(HoldDecisionException.class);
    }

    @Test
    void shouldTreatRetryingTheIncidentInOperate_asApproval() {
        JobRef job = db.newJob();
        LeaseRef lease = heldWithIncident(job);

        assertThat(db.offer(job, "native-9", RerunPolicy.HOLD).result()).isEqualTo(OfferResult.DISPATCHED);
        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.RERUN_APPROVED);
        assertThat(db.jdbc.sql("SELECT decided_by FROM dispatch WHERE id = ?").param(lease.dispatchId()).query(String.class).single()).isEqualTo("operate");
    }

    // ---- run-once steps

    @Test
    void shouldReuseAFinishedStep_inALaterRun() {
        JobRef job = db.newJob();
        LeaseRef first = db.claimed(job, RerunPolicy.RERUN, "w1");
        assertThat(db.effects.begin(first, "charge", "a").result()).isEqualTo(EffectResult.PROCEED);
        assertThat(db.effects.finish(first, "charge", "{\"id\": 42}")).isTrue();
        db.loseWorker(first.dispatchId());

        LeaseRef second = db.leaseOf(db.offer(job, "n2", RerunPolicy.RERUN).dispatchId(), "w2");
        db.ledger.claim(second);

        assertThat(db.effects.begin(second, "charge", "b").result()).isEqualTo(EffectResult.ALREADY_DONE);
        assertThat(db.effects.begin(second, "charge", "b").storedJson()).contains("42");
    }

    @Test
    void shouldHoldEvenASafeJob_whenAStepWasStartedButNotFinished() {
        LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.RERUN, "w1");
        db.effects.begin(lease, "charge", "a");
        assertThat(db.effects.begin(lease, "charge", "a").result()).isEqualTo(EffectResult.PROCEED);

        db.loseWorker(lease.dispatchId());

        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.HELD);
    }

    @Test
    void shouldHoldTheJob_whenAnUnfinishedStepIsStartedAgain() {
        LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
        db.effects.begin(lease, "charge", "a");

        assertThat(db.effects.begin(lease, "charge", "b").result()).isEqualTo(EffectResult.IN_DOUBT);
        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.HELD);
    }

    @Test
    void shouldAllowAnotherTry_whenTheStepCertainlyDidNotHappen() {
        LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
        db.effects.begin(lease, "charge", "a");
        assertThat(db.effects.release(lease, "charge")).isTrue();

        assertThat(db.effects.begin(lease, "charge", "b").result()).isEqualTo(EffectResult.PROCEED);
        assertThat(db.effects.begin(new LeaseRef(lease.dispatchId(), "guess", 1, "w1", "c"), "charge", "c").result()).isEqualTo(EffectResult.STALE);
    }

    // ---- Zeebe's lock

    @Test
    void shouldRenewALockAtHalfTime_evenWhileHeartbeatsKeepArriving() {
        LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
        assertThat(renewals(lease)).isEmpty();
        db.jdbc.sql("UPDATE dispatch SET zeebe_deadline = now() + interval '299 seconds' WHERE id = ?").param(lease.dispatchId()).update();
        db.ledger.claim(lease);

        List<LockRenewal> due = renewals(lease);
        assertThat(due).hasSize(1);
        assertThat(renewals(lease)).as("hidden from other replicas").isEmpty();
        db.recovery.lockRenewed(due.getFirst(), SettleOutcome.ACCEPTED, CHECK);
        db.jdbc.sql("UPDATE dispatch SET next_renewal_at = now() WHERE id = ?").param(lease.dispatchId()).update();
        assertThat(renewals(lease)).isEmpty();
    }

    @Test
    void shouldAskZeebeRegularly_whetherARunningJobStillExists() {
        LeaseRef running = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
        LeaseRef waiting = db.dispatched(db.newJob(), RerunPolicy.HOLD, "w1");
        db.jdbc.sql("UPDATE dispatch SET claimed_at = now() - interval '30 seconds' WHERE id = ?").param(running.dispatchId()).update();

        List<LockRenewal> due = renewals(running);
        assertThat(due).hasSize(1);
        assertThat(renewals(waiting)).as("no worker to tell").isEmpty();
        db.recovery.lockRenewed(due.getFirst(), SettleOutcome.ACCEPTED, CHECK);
        assertThat(secondsToNextRenewal(running)).isBetween(25, 30);
    }

    @Test
    void shouldRenewAShortLockInTime_afterEachRenewal() {
        LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
        db.jdbc.sql("UPDATE dispatch SET zeebe_timeout_seconds = 10, zeebe_deadline = now() + interval '4 seconds' WHERE id = ?").param(lease.dispatchId()).update();

        List<LockRenewal> due = renewals(lease);
        assertThat(secondsToNextRenewal(lease)).as("another replica can take over before the lock ends").isLessThanOrEqualTo(5);
        db.recovery.lockRenewed(due.getFirst(), SettleOutcome.ACCEPTED, CHECK);

        assertThat(secondsToNextRenewal(lease)).isLessThanOrEqualTo(5);
    }

    @Test
    void shouldTellTheWorkerToStop_whenItsProcessWasCancelled() {
        LeaseRef running = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
        LeaseRef waiting = db.dispatched(db.newJob(), RerunPolicy.HOLD, "w1");
        for (LeaseRef lease : List.of(running, waiting)) {
            db.recovery.lockRenewed(new LockRenewal(lease.dispatchId(), new JobRef("e", 1), "native-1", Duration.ofMinutes(1)), SettleOutcome.JOB_GONE, CHECK);
        }

        assertThat(db.ledger.claim(running).cancelRequested()).isTrue();
        assertThat(db.ledger.claim(waiting).result()).isEqualTo(ClaimResult.STALE);
        db.ledger.answer(running, DONE);
        db.settle(running.dispatchId(), SettleOutcome.JOB_GONE);
        assertThat(db.state(running.dispatchId())).isEqualTo(DispatchState.CANCELLED);
    }

    @Test
    void shouldEndAWaitingAnswer_whenItsJobIsGone() {
        LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
        db.ledger.answer(lease, DONE);
        db.settle(lease.dispatchId(), SettleOutcome.NOT_ACTIVATED);
        assertThat(db.settle.typesWaitingForAnOffer()).contains(new JobTypeRef("e", "t", "charge"));

        db.recovery.lockRenewed(new LockRenewal(lease.dispatchId(), new JobRef("e", 1), "native-1", Duration.ofMinutes(1)), SettleOutcome.JOB_GONE, CHECK);

        assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.CANCELLED);
        assertThat(db.commands(lease.dispatchId())).containsExactly("COMPLETE:DONE");
    }

    @Test
    void shouldLeaveOutSystems_thatAreStillAtWork() {
        LeaseRef answered = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
        db.ledger.answer(answered, DONE);
        LeaseRef waiting = db.dispatched(db.newJob(), RerunPolicy.HOLD, "w1");
        LeaseRef running = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");
        db.jdbc.sql("UPDATE dispatch SET claimed_at = now() - interval '30 seconds' WHERE id = ?").param(running.dispatchId()).update();

        assertThat(db.settle.take(1000, Duration.ofMinutes(1), Set.of("e"))).isEmpty();
        assertThat(db.outbox.take(1000, Duration.ofMinutes(1), Set.of("redis"))).isEmpty();
        assertThat(db.recovery.takeLocksToRenew(1000, Duration.ofSeconds(20), CHECK, Set.of("e"))).isEmpty();

        assertThat(db.send(answered.dispatchId())).hasSize(1);
        assertThat(db.outbox.take(1000, Duration.ofMinutes(1), Set.of("kafka")).stream().map(OutboxMessage::dispatchId)).contains(waiting.dispatchId());
        assertThat(renewals(running)).singleElement().extracting(LockRenewal::nativeLeaseToken).isEqualTo("native-1");
    }

    private static List<LockRenewal> renewals(LeaseRef lease) {
        return db.recovery.takeLocksToRenew(1000, Duration.ofSeconds(20), CHECK, Set.of()).stream().filter(renewal -> renewal.dispatchId().equals(lease.dispatchId())).toList();
    }

    private static int secondsToNextRenewal(LeaseRef lease) {
        return db.jdbc.sql("SELECT ceil(extract(epoch FROM next_renewal_at - now())) FROM dispatch WHERE id = ?").param(lease.dispatchId()).query(Integer.class).single();
    }

    private static LeaseRef heldWithIncident(JobRef job) {
        LeaseRef lease = db.claimed(job, RerunPolicy.HOLD, "w1");
        db.loseWorker(lease.dispatchId());
        db.settle(lease.dispatchId(), SettleOutcome.ACCEPTED);
        return lease;
    }
}
