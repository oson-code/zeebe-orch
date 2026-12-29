package uz.osoncode.zeebeorch.ledger;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import liquibase.Contexts;
import liquibase.Liquibase;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.exception.LiquibaseException;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.testcontainers.containers.Container;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** One PostgreSQL container per test run. Each caller gets its own empty database, so test classes can run side by side. */
public final class LedgerDatabase {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine").withCommand("postgres", "-c", "fsync=off", "-c", "max_connections=300");

    static {
        java.util.logging.Logger.getLogger("liquibase").setLevel(java.util.logging.Level.WARNING);
        POSTGRES.start();
    }

    private LedgerDatabase() {
    }

    /** @return an empty database. */
    public static HikariDataSource empty(String name) {
        try (Connection admin = POSTGRES.createConnection("")) {
            admin.createStatement().execute(java.text.MessageFormat.format("CREATE DATABASE {0}", name));
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(java.text.MessageFormat.format("jdbc:postgresql://{0}:{1,number,#}/{2}", POSTGRES.getHost(), POSTGRES.getMappedPort(5432), name));
        config.setUsername(POSTGRES.getUsername());
        config.setPassword(POSTGRES.getPassword());
        config.setMaximumPoolSize(40);
        config.setMinimumIdle(1);
        return new HikariDataSource(config);
    }

    /** @return a database with the full schema. */
    public static HikariDataSource migrated(String name) {
        HikariDataSource dataSource = empty(name);
        liquibase(dataSource, liquibase -> liquibase.update(new Contexts()));
        return dataSource;
    }

    /** @return the tables, indexes, functions and triggers of a database as SQL, without Liquibase's own tables. */
    public static String schema(String name) {
        try {
            Container.ExecResult dump = POSTGRES.execInContainer("pg_dump", "-U", POSTGRES.getUsername(), "--schema-only", "--no-owner", "--no-privileges", "--exclude-table=databasechangelog*", name);
            if (dump.getExitCode() != 0) {
                throw new IllegalStateException(dump.getStderr());
            }
            // pg_dump's version, session settings and one-off keys say nothing about the schema
            return dump.getStdout().lines().filter(line -> !line.startsWith("--") && !line.startsWith("SET ") && !line.startsWith("SELECT pg_catalog") && !line.startsWith("\\"))
                    .collect(Collectors.joining("\n")).replaceAll("\n{3,}", "\n\n").strip();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** Something to do with Liquibase. */
    @FunctionalInterface
    public interface Task {
        void run(Liquibase liquibase) throws LiquibaseException;
    }

    public static void liquibase(DataSource dataSource, Task task) {
        try (Connection connection = dataSource.getConnection()) {
            task.run(new Liquibase("db/changelog/db.changelog-master.xml", new ClassLoaderResourceAccessor(),
                    DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection))));
        } catch (SQLException | LiquibaseException e) {
            throw new IllegalStateException(e);
        }
    }
}
