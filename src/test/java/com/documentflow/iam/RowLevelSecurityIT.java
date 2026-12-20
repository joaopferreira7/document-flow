package com.documentflow.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.documentflow.TestcontainersConfiguration;
import com.documentflow.shared.tenant.TenantContext;
import com.documentflow.support.ApiIntegrationTest;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * O banco recusa linhas de outra organização mesmo sem filtro na consulta. Aqui o SQL vai direto pela
 * conexão da aplicação, sem o Hibernate, que é o caso que o {@code @TenantId} não cobre.
 */
class RowLevelSecurityIT extends ApiIntegrationTest {

    @Autowired
    DataSource applicationDataSource;

    @Test
    void everyTableThatBelongsToAnOrganizationHasAPolicy() {
        List<String> unprotected = jdbc.sql("""
                SELECT c.relname FROM pg_class c
                JOIN pg_namespace n ON n.oid = c.relnamespace AND n.nspname = 'public'
                WHERE c.relkind IN ('r', 'p')
                  AND (c.relname = 'organization' OR EXISTS (SELECT 1 FROM pg_attribute a
                      WHERE a.attrelid = c.oid AND a.attname = 'organization_id' AND NOT a.attisdropped))
                  AND (NOT c.relrowsecurity OR NOT EXISTS (SELECT 1 FROM pg_policy p WHERE p.polrelid = c.oid))
                ORDER BY 1
                """).query(String.class).list();

        assertThat(unprotected).isEmpty();
    }

    @Test
    void theApplicationRoleCannotGoAroundThePolicies() {
        assertThat(jdbc.sql("""
                SELECT r.rolbypassrls OR r.rolsuper OR EXISTS (SELECT 1 FROM pg_tables t
                    WHERE t.schemaname = 'public' AND t.tableowner = r.rolname)
                FROM pg_roles r WHERE r.rolname = :role
                """).param("role", TestcontainersConfiguration.APP_USER).query(Boolean.class).single()).isFalse();
    }

    @Test
    void anUnfilteredQueryReadsOnlyTheRowsOfTheCurrentOrganization() throws Exception {
        UUID mine = UUID.fromString(register("Organização A").organizationId());
        UUID other = UUID.fromString(register("Organização B").organizationId());

        assertThat(TenantContext.callAs(mine, () -> organizations("company", "organization_id")))
                .containsExactly(mine);
        assertThat(TenantContext.callAs(mine, () -> organizations("organization", "id"))).containsExactly(mine);
        assertThat(TenantContext.callAsSystem(() -> organizations("company", "organization_id")))
                .contains(mine, other);
    }

    @Test
    void withoutAnOrganizationNothingIsRead() throws Exception {
        register("Organização A");

        assertThat(organizations("company", "organization_id")).isEmpty();
        assertThat(organizations("audit_log", "organization_id")).isEmpty();
    }

    @Test
    void aRowOfAnotherOrganizationCannotBeWrittenOrMoved() throws Exception {
        UUID mine = UUID.fromString(register("Organização A").organizationId());
        UUID other = UUID.fromString(register("Organização B").organizationId());

        assertThatThrownBy(() -> TenantContext.callAs(mine, () -> app().sql("""
                INSERT INTO rule_setting (id, organization_id, rule_code, enabled, severity, parameters, version,
                    created_at, updated_at)
                VALUES (gen_random_uuid(), :org, 'UNIT_PRICE_MISMATCH', true, 'HIGH', '{}'::jsonb, 0, now(), now())
                """).param("org", other).update()))
                .isInstanceOf(DataAccessException.class)
                .hasStackTraceContaining("row-level security");
        assertThatThrownBy(() -> TenantContext.callAs(mine,
                () -> app().sql("UPDATE company SET organization_id = :org").param("org", other).update()))
                .isInstanceOf(DataAccessException.class);
        assertThat(TenantContext.callAs(mine, () -> app()
                .sql("UPDATE company SET legal_name = legal_name WHERE organization_id = :org")
                .param("org", other).update())).isZero();
    }

    private JdbcClient app() {
        return JdbcClient.create(applicationDataSource);
    }

    private List<UUID> organizations(String table, String column) {
        return app().sql("SELECT DISTINCT " + column + " FROM " + table + " WHERE " + column + " IS NOT NULL")
                .query(UUID.class).list();
    }
}
