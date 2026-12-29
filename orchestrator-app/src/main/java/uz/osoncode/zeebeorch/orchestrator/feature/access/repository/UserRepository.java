package uz.osoncode.zeebeorch.orchestrator.feature.access.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uz.osoncode.zeebeorch.orchestrator.feature.access.entity.UserAccount;

@Repository
@RequiredArgsConstructor
public class UserRepository {

    private static final String COLUMNS = "SELECT id, username, password_hash, display_name, enabled, locked_until FROM app_user";

    private final JdbcClient jdbc;

    public Optional<UserAccount> findByUsername(String username) {
        return jdbc.sql(MessageFormat.format("{0} WHERE lower(username) = lower(?)", COLUMNS)).param(username).query(UserRepository::user).optional();
    }

    public Optional<UserAccount> findById(UUID id) {
        return jdbc.sql(MessageFormat.format("{0} WHERE id = ?", COLUMNS)).param(id).query(UserRepository::user).optional();
    }

    public List<UserAccount> findAll() {
        return jdbc.sql(MessageFormat.format("{0} ORDER BY username", COLUMNS)).query(UserRepository::user).list();
    }

    public boolean isEmpty() {
        return jdbc.sql("SELECT NOT EXISTS (SELECT 1 FROM app_user)").query(Boolean.class).single();
    }

    public UUID insert(String username, String passwordHash, String displayName) {
        return jdbc.sql("INSERT INTO app_user (username, password_hash, display_name) VALUES (?, ?, COALESCE(?, ?)) RETURNING id").params(username, passwordHash, displayName, username).query(UUID.class).single();
    }

    public void update(UUID id, String displayName, boolean enabled) {
        jdbc.sql("UPDATE app_user SET display_name = COALESCE(?, display_name), enabled = ?, updated_at = now() WHERE id = ?").params(displayName, enabled, id).update();
    }

    public void changePassword(UUID id, String passwordHash) {
        jdbc.sql("UPDATE app_user SET password_hash = ?, failed_attempts = 0, locked_until = NULL, updated_at = now() WHERE id = ?").params(passwordHash, id).update();
    }

    /** Counts a wrong password, and locks the account when there were too many in a row. */
    public void countFailure(UUID id, int limit, Duration lockFor) {
        jdbc.sql("""
                UPDATE app_user SET failed_attempts = CASE WHEN failed_attempts + 1 >= :limit THEN 0 ELSE failed_attempts + 1 END,
                       locked_until = CASE WHEN failed_attempts + 1 >= :limit THEN now() + make_interval(secs => :seconds) ELSE locked_until END
                WHERE id = :id""").param("limit", limit).param("seconds", lockFor.toSeconds()).param("id", id).update();
    }

    public boolean isLocked(UUID id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM app_user WHERE id = ? AND locked_until > now())").param(id).query(Boolean.class).single();
    }

    /** Leaves a lock alone that another attempt has just set. */
    public void clearFailures(UUID id) {
        jdbc.sql("UPDATE app_user SET failed_attempts = 0, locked_until = NULL WHERE id = ? AND (failed_attempts > 0 OR locked_until IS NOT NULL) AND (locked_until IS NULL OR locked_until <= now())").param(id).update();
    }

    private static UserAccount user(ResultSet row, int number) throws SQLException {
        Timestamp locked = row.getTimestamp("locked_until");
        return new UserAccount(row.getObject("id", UUID.class), row.getString("username"), row.getString("password_hash"), row.getString("display_name"), row.getBoolean("enabled"),
                locked == null ? null : locked.toInstant());
    }
}
