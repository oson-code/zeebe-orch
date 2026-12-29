package uz.osoncode.zeebeorch.orchestrator.feature.gateway.repository;

import java.time.Duration;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uz.osoncode.zeebeorch.orchestrator.feature.gateway.entity.CommandKey;
import uz.osoncode.zeebeorch.orchestrator.feature.gateway.entity.StoredCommand;
import uz.osoncode.zeebeorch.orchestrator.feature.gateway.enums.IdempotencyState;

@Repository
@RequiredArgsConstructor
public class IdempotencyRepository {

    private final JdbcClient jdbc;

    /** @return false when the key was used before. */
    public boolean start(CommandKey key, String requestHash, Duration keep) {
        jdbc.sql("DELETE FROM idempotent_command WHERE environment = ? AND principal = ? AND idempotency_key = ? AND expires_at < now()").params(key.environment(), key.principal(), key.key()).update();
        return jdbc.sql("""
                INSERT INTO idempotent_command (environment, principal, idempotency_key, request_hash, state, expires_at)
                VALUES (?, ?, ?, ?, 'STARTED', now() + make_interval(secs => ?)) ON CONFLICT DO NOTHING""")
                .params(key.environment(), key.principal(), key.key(), requestHash, keep.toSeconds()).update() == 1;
    }

    public Optional<StoredCommand> find(CommandKey key) {
        return jdbc.sql("SELECT request_hash, state, COALESCE(status_code, 0), content_type, response_body FROM idempotent_command WHERE environment = ? AND principal = ? AND idempotency_key = ?")
                .params(key.environment(), key.principal(), key.key())
                .query((row, n) -> new StoredCommand(row.getString(1), IdempotencyState.valueOf(row.getString(2)), row.getInt(3), row.getString(4), row.getBytes(5))).optional();
    }

    public void finish(CommandKey key, int status, String contentType, byte[] body) {
        jdbc.sql("UPDATE idempotent_command SET state = 'DONE', status_code = ?, content_type = ?, response_body = ? WHERE environment = ? AND principal = ? AND idempotency_key = ?")
                .params(status, contentType, body, key.environment(), key.principal(), key.key()).update();
    }

    /** Forgets a command that certainly had no effect, so the same key can be tried again. */
    public void forget(CommandKey key) {
        jdbc.sql("DELETE FROM idempotent_command WHERE environment = ? AND principal = ? AND idempotency_key = ?").params(key.environment(), key.principal(), key.key()).update();
    }

    public int deleteExpired() {
        return jdbc.sql("DELETE FROM idempotent_command WHERE expires_at < now()").update();
    }
}
