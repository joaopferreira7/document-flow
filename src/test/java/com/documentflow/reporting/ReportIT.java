package com.documentflow.reporting;

import static com.documentflow.support.CsvFiles.paymentLine;
import static com.documentflow.support.CsvFiles.payments;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.documentflow.support.ApiIntegrationTest;
import com.documentflow.support.NfeXml;
import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/** Resumo e exportação das divergências, com um nome de fornecedor que tenta virar fórmula. */
class ReportIT extends ApiIntegrationTest {

    private static final String HOSTILE_NAME = "=HYPERLINK(\"http://exemplo.invalid\";\"Fornecedor\")";

    private Session owner;

    /**
     * Três divergências: a nota cita um pedido que não existe, a duplicata dela venceu e há um pagamento sem
     * nota, de referência também hostil.
     */
    @BeforeEach
    void plant() throws Exception {
        owner = register("Relatórios");
        uploadAndProcess(owner, new NfeXml().issuer(NfeXml.SUPPLIER, HOSTILE_NAME)
                .installments(NfeXml.installment("001", "2026-10-10", "100.00")).bytes());
        String documentId = JsonPath.read(upload(owner, "pagamentos.csv",
                payments(paymentLine("=1+1", "33,00", null, 999_999)), "PAYMENT_CSV")
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString(), "$.id");
        process(documentId);
    }

    @Test
    void theSummaryCountsBySeverityRuleSupplierAndMonth() throws Exception {
        String month = LocalDate.now(ZoneId.of("America/Sao_Paulo")).toString().substring(0, 7);

        summary(owner, "")
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.bySeverity[0].severity").value("CRITICAL"))
                .andExpect(jsonPath("$.bySeverity[0].total").value(0))
                .andExpect(jsonPath("$.bySeverity[1].severity").value("HIGH"))
                .andExpect(jsonPath("$.bySeverity[1].total").value(2))
                .andExpect(jsonPath("$.bySeverity[2].total").value(1))
                .andExpect(jsonPath("$.byRule.length()").value(3))
                .andExpect(jsonPath("$.bySupplier.length()").value(1))
                .andExpect(jsonPath("$.bySupplier[0].legalName").value(HOSTILE_NAME))
                .andExpect(jsonPath("$.bySupplier[0].taxId").value(NfeXml.SUPPLIER))
                .andExpect(jsonPath("$.bySupplier[0].total").value(3))
                .andExpect(jsonPath("$.byMonth[0].month").value(month))
                .andExpect(jsonPath("$.byMonth[0].total").value(3));
    }

    @Test
    void theFiltersNarrowTheSummaryAndTheSettledOnesAreLeftOut() throws Exception {
        String found = mvc.perform(as(owner, get("/api/v1/findings?ruleCode=PAYMENT_WITHOUT_INVOICE")))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(as(owner, json(post("/api/v1/findings/" + JsonPath.read(found, "$.content[0].id") + "/dismiss"),
                        "{\"version\": %d, \"comment\": \"conferido\"}"
                                .formatted(JsonPath.<Integer>read(found, "$.content[0].version")))))
                .andExpect(status().isOk());
        String supplier = firstIdIn(owner, "/api/v1/suppliers");
        LocalDate today = LocalDate.now(ZoneId.of("America/Sao_Paulo"));

        summary(owner, "").andExpect(jsonPath("$.total").value(2));
        summary(owner, "?status=DISMISSED").andExpect(jsonPath("$.total").value(1));
        summary(owner, "?status=DISMISSED&status=OPEN").andExpect(jsonPath("$.total").value(3));
        summary(owner, "?severity=MEDIUM").andExpect(jsonPath("$.total").value(1));
        summary(owner, "?ruleCode=ORDER_REFERENCE_NOT_FOUND").andExpect(jsonPath("$.total").value(1));
        summary(owner, "?supplierId=" + supplier).andExpect(jsonPath("$.total").value(2));
        summary(owner, "?supplierId=" + UUID.randomUUID()).andExpect(jsonPath("$.total").value(0));
        summary(owner, "?companyId=" + companyIdOf(owner)).andExpect(jsonPath("$.total").value(2));
        summary(owner, "?from=" + today + "&to=" + today).andExpect(jsonPath("$.total").value(2));
        summary(owner, "?to=" + today.minusDays(1)).andExpect(jsonPath("$.total").value(0));
        mvc.perform(as(owner, get("/api/v1/reports/summary?from=2026-02-02&to=2026-01-01")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theExportBringsReadableColumnsAndNeutralizesFormulas() throws Exception {
        var response = mvc.perform(as(owner, get("/api/v1/reports/findings.csv")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"divergencias.csv\""))
                .andReturn().getResponse();

        List<CSVRecord> rows = parse(response.getContentAsByteArray());

        assertThat(rows.getFirst().toList()).containsExactly("gravidade", "regra", "situacao", "empresa_cnpj",
                "fornecedor_cnpj", "fornecedor", "nota", "pedido", "pagamento", "esperado", "encontrado", "detalhes",
                "aberta_em", "atualizada_em", "id");
        assertThat(rows).hasSize(4);
        assertThat(rows.stream().skip(1)).allSatisfy(row -> {
            assertThat(row.get(5)).isEqualTo("'" + HOSTILE_NAME);
            assertThat(row.get(2)).isEqualTo("OPEN");
            assertThat(row.get(3)).isEqualTo("11.222.333/0001-81");
            assertThat(row.toList()).noneMatch(cell -> cell.startsWith("="));
        });
        assertThat(rows.stream().skip(1).map(row -> row.get(1) + " " + row.get(6) + " " + row.get(8)))
                .containsExactlyInAnyOrder("ORDER_REFERENCE_NOT_FOUND 1042 ", "INSTALLMENT_UNPAID 1042 ",
                        "PAYMENT_WITHOUT_INVOICE  '=1+1");
        // as gravidades mais altas primeiro
        assertThat(rows.getLast().get(0)).isEqualTo("MEDIUM");
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'REPORT_EXPORTED'"
                        + " AND organization_id = :org")
                .param("org", UUID.fromString(owner.organizationId())).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void anotherOrganizationSeesNothingEvenAskingByTheirIds() throws Exception {
        Session other = register("Outra Organização");
        String supplier = firstIdIn(owner, "/api/v1/suppliers");
        String filters = "?supplierId=" + supplier + "&companyId=" + companyIdOf(owner);

        summary(other, "").andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.bySupplier.length()").value(0));
        summary(other, filters).andExpect(jsonPath("$.total").value(0));
        assertThat(parse(mvc.perform(as(other, get("/api/v1/reports/findings.csv" + filters))).andReturn()
                .getResponse().getContentAsByteArray())).hasSize(1);
    }

    private ResultActions summary(Session session, String query) throws Exception {
        return mvc.perform(as(session, get("/api/v1/reports/summary" + query))).andExpect(status().isOk());
    }

    private static List<CSVRecord> parse(byte[] file) throws IOException {
        String text = new String(file, StandardCharsets.UTF_8);
        assertThat(text).startsWith("\uFEFF");
        return CSVFormat.DEFAULT.builder().setDelimiter(';').get()
                .parse(new StringReader(text.substring(1))).getRecords();
    }
}
