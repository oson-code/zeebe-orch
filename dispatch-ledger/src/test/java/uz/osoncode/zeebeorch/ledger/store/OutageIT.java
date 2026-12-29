package uz.osoncode.zeebeorch.ledger.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.ledger.enums.DispatchState;
import uz.osoncode.zeebeorch.ledger.enums.RerunPolicy;
import uz.osoncode.zeebeorch.ledger.model.LeaseRef;

/** Alone in its database, because an outage touches every run. */
class OutageIT {

    @Test
    void shouldGiveWorkersTheirTimeBack_afterTheOrchestratorWasDown() {
        try (LedgerFixture db = new LedgerFixture("ledger_outage")) {
            Duration normalGap = Duration.ofSeconds(30);
            assertThat(db.recovery.noteReaperRun(normalGap)).isFalse();
            LeaseRef lease = db.claimed(db.newJob(), RerunPolicy.HOLD, "w1");

            db.expire(lease.dispatchId(), "lease_expires_at");
            db.jdbc.sql("UPDATE scheduler_state SET last_run_at = now() - interval '10 minutes'").update();

            assertThat(db.recovery.noteReaperRun(normalGap)).isTrue();
            assertThat(db.recovery.suspectSilent(1000)).isEmpty();
            assertThat(db.state(lease.dispatchId())).isEqualTo(DispatchState.CLAIMED);

            // without another gap, silence counts again
            db.expire(lease.dispatchId(), "lease_expires_at");
            assertThat(db.recovery.noteReaperRun(normalGap)).isFalse();
            assertThat(db.recovery.suspectSilent(1000)).containsExactly(lease.dispatchId());
        }
    }

    @Test
    void shouldGiveLeavingWorkersTheTimeThatPassed_whileTheOrchestratorWasDown() {
        try (LedgerFixture db = new LedgerFixture("ledger_outage_drain")) {
            db.recovery.noteReaperRun(Duration.ofSeconds(30));
            db.jdbc.sql("""
                    INSERT INTO worker (id, owner_principal, owner_epoch, state, capabilities, metadata, last_heartbeat_at, drain_deadline, drain_reason) VALUES
                      ('leaving', 'x', 1, 'DRAINING', '[]', '{}', now() - interval '10 minutes', now() - interval '6 minutes', 'REQUESTED'),
                      ('late', 'x', 1, 'DRAINING', '[]', '{}', now() - interval '20 minutes', now() - interval '15 minutes', 'REQUESTED')""").update();
            db.jdbc.sql("UPDATE scheduler_state SET last_run_at = now() - interval '10 minutes'").update();

            db.recovery.noteReaperRun(Duration.ofSeconds(30));

            assertThat(secondsLeft(db, "leaving")).isBetween(230, 240);
            assertThat(secondsLeft(db, "late")).isBetween(50, 60);
        }
    }

    private static int secondsLeft(LedgerFixture db, String worker) {
        return db.jdbc.sql("SELECT ceil(extract(epoch FROM drain_deadline - now())) FROM worker WHERE id = ?").param(worker).query(Integer.class).single();
    }
}
