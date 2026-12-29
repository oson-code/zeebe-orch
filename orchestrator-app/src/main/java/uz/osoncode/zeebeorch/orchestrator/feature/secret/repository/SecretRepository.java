package uz.osoncode.zeebeorch.orchestrator.feature.secret.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.MessageFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.dto.SecretView;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.entity.SealedSecret;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.service.SecretBox;

@Repository
@RequiredArgsConstructor
public class SecretRepository {

    private static final String SEALED = "SELECT id, tenant_id, name, key_id, nonce, cipher_text FROM secret";

    private final JdbcClient jdbc;

    public List<SecretView> findAll() {
        return jdbc.sql("SELECT id, tenant_id, name, key_id, updated_by, updated_at FROM secret ORDER BY tenant_id, name")
                .query((row, n) -> new SecretView(row.getObject(1, UUID.class), row.getString(2), row.getString(3), row.getString(4), row.getString(5), row.getTimestamp(6).toInstant())).list();
    }

    public Optional<SealedSecret> findById(UUID id) {
        return jdbc.sql(MessageFormat.format("{0} WHERE id = ?", SEALED)).param(id).query(SecretRepository::sealed).optional();
    }

    public List<SealedSecret> findNotEncryptedWith(String keyId) {
        return jdbc.sql(MessageFormat.format("{0} WHERE key_id <> ? FOR UPDATE", SEALED)).param(keyId).query(SecretRepository::sealed).list();
    }

    public UUID save(String tenantId, String name, SecretBox.Sealed sealed, String by) {
        return jdbc.sql("""
                INSERT INTO secret (tenant_id, name, cipher_text, nonce, key_id, updated_by) VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (tenant_id, name) DO UPDATE SET cipher_text = excluded.cipher_text, nonce = excluded.nonce, key_id = excluded.key_id, updated_by = excluded.updated_by, updated_at = now()
                RETURNING id""").params(tenantId, name, sealed.cipherText(), sealed.nonce(), sealed.keyId(), by).query(UUID.class).single();
    }

    public boolean delete(UUID id) {
        return jdbc.sql("DELETE FROM secret WHERE id = ?").param(id).update() == 1;
    }

    public boolean isUsed(UUID id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM managed_worker_secret WHERE secret_id = ?)").param(id).query(Boolean.class).single();
    }

    private static SealedSecret sealed(ResultSet row, int number) throws SQLException {
        return new SealedSecret(row.getObject(1, UUID.class), row.getString(2), row.getString(3), row.getString(4), row.getBytes(5), row.getBytes(6));
    }
}
