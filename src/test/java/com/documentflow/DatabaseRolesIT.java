package com.documentflow;

import static com.documentflow.TestcontainersConfiguration.MIGRATOR_PASSWORD;
import static com.documentflow.TestcontainersConfiguration.MIGRATOR_USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.DriverManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * A aplicação conecta com um usuário que só mexe em dados.
 * Se alguém tentar alterar a estrutura do banco pela aplicação, o PostgreSQL recusa.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DatabaseRolesIT {

    @Autowired
    JdbcTemplate appConnection;

    @Autowired
    PostgreSQLContainer postgres;

    @Test
    void applicationUserCannotChangeTheSchema() {
        assertThatThrownBy(() -> appConnection.execute("CREATE TABLE invasor (id int)"))
                .isInstanceOf(DataAccessException.class)
                .rootCause()
                .hasMessageContaining("permission denied for schema public");
    }

    @Test
    void tablesCreatedByMigrationsAreReadableAndWritableByTheApplication() throws Exception {
        try (var migrator = DriverManager.getConnection(postgres.getJdbcUrl(), MIGRATOR_USER, MIGRATOR_PASSWORD);
             var statement = migrator.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS sonda_permissao (id serial PRIMARY KEY, nome text)");
        }

        appConnection.update("INSERT INTO sonda_permissao (nome) VALUES ('ok')");

        assertThat(appConnection.queryForObject("SELECT count(*) FROM sonda_permissao", Integer.class)).isPositive();
    }

    @Test
    void auditTrailIsInsertOnlyForTheApplication() {
        appConnection.update("""
                INSERT INTO audit_log (id, action, occurred_at) VALUES (gen_random_uuid(), 'SONDA', now())
                """);

        assertThatThrownBy(() -> appConnection.update("UPDATE audit_log SET action = 'ALTERADA'"))
                .rootCause().hasMessageContaining("permission denied for table audit_log");
        assertThatThrownBy(() -> appConnection.update("DELETE FROM audit_log"))
                .rootCause().hasMessageContaining("permission denied for table audit_log");
    }

    @Test
    void documentHistoryIsInsertOnlyForTheApplication() {
        assertThatThrownBy(() -> appConnection.update("UPDATE document_status_history SET reason = 'x'"))
                .rootCause().hasMessageContaining("permission denied for table document_status_history");
        assertThatThrownBy(() -> appConnection.update("DELETE FROM document_status_history"))
                .rootCause().hasMessageContaining("permission denied for table document_status_history");
    }

    @Test
    void findingHistoryIsInsertOnlyForTheApplication() {
        assertThatThrownBy(() -> appConnection.update("UPDATE finding_event SET comment = 'x'"))
                .rootCause().hasMessageContaining("permission denied for table finding_event");
        assertThatThrownBy(() -> appConnection.update("DELETE FROM finding_event"))
                .rootCause().hasMessageContaining("permission denied for table finding_event");
    }

    @Test
    void migrationsRanAsTheSchemaOwner() {
        try (var migrator = DriverManager.getConnection(postgres.getJdbcUrl(), MIGRATOR_USER, MIGRATOR_PASSWORD);
             var statement = migrator.createStatement();
             var rs = statement.executeQuery("SELECT installed_by, success FROM flyway_schema_history WHERE version = '1'")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("installed_by")).isEqualTo(MIGRATOR_USER);
            assertThat(rs.getBoolean("success")).isTrue();
        } catch (java.sql.SQLException e) {
            throw new AssertionError(e);
        }
    }
}
