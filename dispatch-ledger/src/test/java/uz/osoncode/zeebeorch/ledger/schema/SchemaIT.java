package uz.osoncode.zeebeorch.ledger.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.List;
import java.util.UUID;
import liquibase.Contexts;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uz.osoncode.zeebeorch.ledger.LedgerDatabase;

class SchemaIT {

    private static HikariDataSource dataSource;
    private static JdbcClient jdbc;

    @BeforeAll
    static void migrate() {
        dataSource = LedgerDatabase.migrated("schema_rules");
        jdbc = JdbcClient.create(dataSource);
    }

    @AfterAll
    static void close() {
        dataSource.close();
    }

    @Test
    void shouldApplyRollBackAndApplyAgain() {
        try (HikariDataSource fresh = LedgerDatabase.empty("schema_rollback")) {
            LedgerDatabase.liquibase(fresh, liquibase -> liquibase.update(new Contexts()));
            int changeSets = JdbcClient.create(fresh).sql("SELECT count(*) FROM databasechangelog").query(Integer.class).single();

            LedgerDatabase.liquibase(fresh, liquibase -> liquibase.rollback(changeSets, ""));
            assertThat(leftovers(fresh)).isEmpty();

            assertThatCode(() -> LedgerDatabase.liquibase(fresh, liquibase -> liquibase.update(new Contexts()))).doesNotThrowAnyException();
        }
    }

    @Test
    void shouldRefuseWeights_thatDoNotTotalTenThousand_whenTheTransactionCommits() {
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        UUID route = route("weights");
        UUID stable = pool("weights-1");
        UUID canary = pool("weights-2");

        assertThatCode(() -> transaction.executeWithoutResult(tx -> {
            target(route, stable, "PRIMARY", 9000);
            target(route, canary, "CANARY", 1000);
        })).doesNotThrowAnyException();
        assertThatThrownBy(() -> transaction.executeWithoutResult(tx ->
                jdbc.sql("UPDATE route_target SET weight_bp = 500 WHERE pool_id = ?").param(canary).update())).hasStackTraceContaining("total 9500, not 10000");
    }

    @Test
    void shouldNeverChangeAPublishedVersionOrAnAuditEvent() {
        UUID worker = jdbc.sql("INSERT INTO managed_worker (name, environment, tenant_id, job_type, language, created_by) VALUES ('w', 'e', 't', 'j', 'JAVASCRIPT', 'x') RETURNING id").query(UUID.class).single();
        jdbc.sql("""
                INSERT INTO managed_worker_version (managed_worker_id, version_number, source_code, source_sha256, transport, libraries, limits, egress_allowlist, camunda_permissions, created_by)
                VALUES (?, 1, 'code', 'x', 'redis', '{}', '{}', '[]', '[]', 'x')""").param(worker).update();
        jdbc.sql("INSERT INTO audit_event (actor, action, subject_type, subject_id) VALUES ('a', 'b', 'c', 'd')").update();

        assertThatThrownBy(() -> jdbc.sql("UPDATE managed_worker_version SET source_code = 'other'").update()).hasStackTraceContaining("immutable");
        assertThatThrownBy(() -> jdbc.sql("UPDATE audit_event SET actor = 'other'").update()).hasStackTraceContaining("immutable");
    }

    /** docs/schema.sql is for reading. Liquibase creates the real schema, so the file must say the same: scripts/schema writes it again. */
    @Test
    void shouldMatchTheDocumentedSchema() throws IOException {
        String actual = MessageFormat.format("{0}\n\n{1}\n", "-- Generated from the Liquibase changelog by scripts/schema. Do not edit or run: the application creates the schema itself.", LedgerDatabase.schema("schema_rules"));
        Files.writeString(Path.of("target", "schema.sql"), actual);

        assertThat(Path.of("..", "docs", "schema.sql")).as("run scripts/schema to write it again").hasContent(actual);
    }

    private static List<String> leftovers(HikariDataSource fresh) {
        return JdbcClient.create(fresh).sql("""
                SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename NOT LIKE 'databasechangelog%'
                UNION ALL SELECT proname FROM pg_proc WHERE pronamespace = 'public'::regnamespace""").query(String.class).list();
    }

    private static UUID route(String jobType) {
        return jdbc.sql("INSERT INTO route (environment, tenant_id, job_type, updated_by) VALUES ('e', 't', ?, 'x') RETURNING id").param(jobType).query(UUID.class).single();
    }

    private static UUID pool(String destination) {
        return jdbc.sql("INSERT INTO worker_pool (environment, tenant_id, job_type, kind, transport, destination, consumer_group) VALUES ('e', 't', 'j', 'SELF_REGISTERED', 'redis', ?, 'g') RETURNING id")
                .param(destination).query(UUID.class).single();
    }

    private static void target(UUID route, UUID pool, String role, int weight) {
        jdbc.sql("INSERT INTO route_target (route_id, pool_id, role, weight_bp) VALUES (?, ?, ?, ?)").params(route, pool, role, weight).update();
    }
}
