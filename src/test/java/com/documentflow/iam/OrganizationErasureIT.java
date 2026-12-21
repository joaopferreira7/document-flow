package com.documentflow.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.documentflow.support.ApiIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** O script de exclusão da LGPD apaga tudo de uma organização, e nada das outras. */
class OrganizationErasureIT extends ApiIntegrationTest {

    private static final Path SCRIPT = Path.of("scripts/delete-organization.sql");

    @Test
    void everyTableOfAnOrganizationIsInTheScript() throws IOException {
        String script = Files.readString(SCRIPT, StandardCharsets.UTF_8);

        assertThat(tables()).isNotEmpty().allSatisfy(table -> assertThat(Pattern
                .compile("DELETE FROM " + table + " WHERE organization_id = :'org';").matcher(script).find())
                .as(table).isTrue());
    }

    @Test
    void erasingAnOrganizationLeavesTheOthersUntouched() throws Exception {
        // a empresa dos arquivos de exemplo, a mesma nas duas organizações
        Session leaving = register("Sai", uniqueEmail("sai"), "12ABC34501DE35");
        Session staying = register("Fica", uniqueEmail("fica"), "12ABC34501DE35");
        for (Session session : List.of(leaving, staying)) {
            send(session, "nfe/nota.xml", null);
            send(session, "csv/pedidos.csv", "PURCHASE_ORDER_CSV");
            send(session, "csv/pagamentos.csv", "PAYMENT_CSV");
        }
        Map<String, Integer> before = rows(staying);
        // o cenário precisa preencher as tabelas ligadas entre si, ou a ordem do script não é testada
        assertThat(List.of("invoice", "invoice_item", "purchase_order", "payment", "payment_link",
                "invoice_order_link", "finding")).allSatisfy(table ->
                assertThat(before.get(table)).as(table).isPositive());

        run(leaving.organizationId());

        assertThat(rows(leaving).values()).containsOnly(0);
        assertThat(rows(staying)).isEqualTo(before);
        assertThat(users(leaving.email())).isZero();
        assertThat(users(staying.email())).isOne();
    }

    private void send(Session session, String fixture, String csvType) throws Exception {
        Path file = Path.of("src/test/resources/fixtures", fixture);
        String body = upload(session, file.getFileName().toString(), Files.readAllBytes(file), csvType)
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        process(JsonPath.read(body, "$.id"));
    }

    private List<String> tables() {
        return jdbc.sql("""
                SELECT c.table_name FROM information_schema.columns c
                WHERE c.table_schema = 'public' AND c.column_name = 'organization_id'
                """).query(String.class).list();
    }

    /** Linhas da organização em cada tabela, a própria organização inclusive. */
    private Map<String, Integer> rows(Session session) {
        Map<String, Integer> rows = new TreeMap<>();
        tables().forEach(table -> rows.put(table, count(table, "organization_id", session)));
        rows.put("organization", count("organization", "id", session));
        return rows;
    }

    private int count(String table, String column, Session session) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE " + column + " = :org::uuid")
                .param("org", session.organizationId()).query(Integer.class).single();
    }

    /** Roda o arquivo como o psql faria: numa conexão só, numa transação. */
    private void run(String organizationId) throws IOException {
        List<String> statements = new ArrayList<>();
        String sql = Files.readString(SCRIPT, StandardCharsets.UTF_8).replaceAll("(?m)^--.*$", "")
                .replace(":'org'", "'" + organizationId + "'");
        for (String statement : sql.split(";")) {
            if (!statement.isBlank()) {
                statements.add(statement);
            }
        }
        inOneTransaction(statements);
    }

    private int users(String email) {
        return jdbc.sql("SELECT count(*) FROM app_user WHERE email = :email").param("email", email)
                .query(Integer.class).single();
    }
}
