package uz.osoncode.zeebeorch.orchestrator.feature.access.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.TokenView;

@Repository
@RequiredArgsConstructor
public class TokenRepository {

    private final JdbcClient jdbc;

    /** A usable token. */
    public record ActiveToken(UUID id, String name) {
    }

    public Optional<ActiveToken> findActive(byte[] hash) {
        return jdbc.sql("SELECT id, name FROM worker_token WHERE token_hash = ? AND revoked_at IS NULL AND (expires_at IS NULL OR expires_at > now())").param(hash)
                .query((row, n) -> new ActiveToken(row.getObject(1, UUID.class), row.getString(2))).optional();
    }

    /** Once a minute is exact enough, and spares a write per request. */
    public void noteUse(UUID id) {
        jdbc.sql("UPDATE worker_token SET last_used_at = now() WHERE id = ? AND (last_used_at IS NULL OR last_used_at < now() - interval '1 minute')").param(id).update();
    }

    public List<TokenView> findAll() {
        return jdbc.sql("SELECT id, name, token_prefix, expires_at, revoked_at, last_used_at, created_by, created_at FROM worker_token ORDER BY created_at DESC")
                .query((row, n) -> new TokenView(row.getObject(1, UUID.class), row.getString(2), row.getString(3), instant(row, 4), instant(row, 5), instant(row, 6), row.getString(7), instant(row, 8))).list();
    }

    public UUID insert(String name, byte[] hash, String prefix, Instant expiresAt, String createdBy) {
        return jdbc.sql("INSERT INTO worker_token (name, token_hash, token_prefix, expires_at, created_by) VALUES (?, ?, ?, ?, ?) RETURNING id")
                .params(name, hash, prefix, expiresAt == null ? null : Timestamp.from(expiresAt), createdBy).query(UUID.class).single();
    }

    /** @return the id, or nothing when this token exists already, even if it was revoked. */
    public Optional<UUID> insertOnce(String name, byte[] hash, String prefix, String createdBy) {
        return jdbc.sql("INSERT INTO worker_token (name, token_hash, token_prefix, created_by) VALUES (?, ?, ?, ?) ON CONFLICT (token_hash) DO NOTHING RETURNING id")
                .params(name, hash, prefix, createdBy).query(UUID.class).optional();
    }

    /** Revokes the tokens of the same name and origin that this one replaces. */
    public void revokeOlder(String name, String createdBy, UUID current) {
        jdbc.sql("UPDATE worker_token SET revoked_at = now() WHERE name = ? AND created_by = ? AND id <> ? AND revoked_at IS NULL").params(name, createdBy, current).update();
    }

    public boolean revoke(UUID id) {
        return jdbc.sql("UPDATE worker_token SET revoked_at = now() WHERE id = ? AND revoked_at IS NULL").param(id).update() == 1;
    }

    private static Instant instant(ResultSet row, int column) throws SQLException {
        Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
