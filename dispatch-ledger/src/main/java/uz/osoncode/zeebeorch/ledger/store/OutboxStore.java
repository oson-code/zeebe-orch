package uz.osoncode.zeebeorch.ledger.store;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;
import uz.osoncode.zeebeorch.ledger.model.OutboxMessage;

/** Messages owed to the brokers. Several replicas may sweep at once: each row goes to one of them at a time. */
public final class OutboxStore {

    private final JdbcClient jdbc;
    private final TransactionOperations transactions;

    public OutboxStore(JdbcClient jdbc, TransactionOperations transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    /**
     * Takes messages that are due and hides them from other replicas for a while. If this process dies, they become
     * due again.
     *
     * @param without transports to leave out.
     */
    public List<OutboxMessage> take(int limit, Duration hideFor, Set<String> without) {
        return jdbc.sql("""
                UPDATE dispatch_outbox SET attempts = attempts + 1, next_attempt_at = now() + make_interval(secs => ?)
                WHERE id IN (SELECT id FROM dispatch_outbox WHERE next_attempt_at <= now() AND transport <> ALL (?) ORDER BY next_attempt_at LIMIT ? FOR UPDATE SKIP LOCKED)
                RETURNING id, dispatch_id, transport, destination, envelope, attempts""").params(hideFor.toMillis() / 1000.0, without.toArray(String[]::new), limit)
                .query((row, n) -> new OutboxMessage(row.getObject("id", UUID.class), row.getObject("dispatch_id", UUID.class), row.getString("transport"),
                        row.getString("destination"), row.getString("envelope"), row.getInt("attempts"))).list();
    }

    /** Records that the broker stored the message, and deletes it here together with its variables. */
    public void published(OutboxMessage message) {
        transactions.executeWithoutResult(tx -> {
            JobLocks.lockRun(jdbc, message.dispatchId());
            jdbc.sql("DELETE FROM dispatch_outbox WHERE id = ?").param(message.id()).update();
            // a fast worker may already have claimed it
            jdbc.sql("UPDATE dispatch SET state = 'PUBLISHED', published_at = now(), updated_at = now() WHERE id = ? AND state = 'PENDING'").param(message.dispatchId()).update();
            jdbc.sql("UPDATE dispatch SET published_at = now() WHERE id = ? AND published_at IS NULL").param(message.dispatchId()).update();
        });
    }

    /** Schedules another attempt. */
    public void failed(OutboxMessage message, String error, Duration retryIn) {
        jdbc.sql("UPDATE dispatch_outbox SET last_error = left(?, 1024), next_attempt_at = now() + make_interval(secs => ?) WHERE id = ?")
                .params(error, retryIn.toMillis() / 1000.0, message.id()).update();
    }

    /** Drops a message that is no longer wanted, such as a shadow copy that keeps failing. */
    public void drop(OutboxMessage message) {
        jdbc.sql("DELETE FROM dispatch_outbox WHERE id = ?").param(message.id()).update();
    }
}
