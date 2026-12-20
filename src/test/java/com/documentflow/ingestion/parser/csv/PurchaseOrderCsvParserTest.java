package com.documentflow.ingestion.parser.csv;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.documentflow.document.DocumentIssue;
import com.documentflow.ingestion.parser.ParseResult;
import com.documentflow.shared.taxid.Cnpj;
import com.documentflow.shared.taxid.Cpf;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PurchaseOrderCsvParserTest {

    private static final String HEADER = "company_cnpj;order_number;supplier_cnpj;supplier_name;issue_date;"
            + "expected_delivery_date;line_number;item_code;gtin;description;unit;quantity;unit_price";

    private final PurchaseOrderCsvParser parser = new PurchaseOrderCsvParser();

    @Test
    void linesWithTheSameCompanyAndNumberFormOneOrder() {
        List<ParseResult.CsvOrder> orders = orders(HEADER,
                line("PC-1001", "2", "B-2", "2", "22,5"),
                line("PC-1001", "1", "A-1", "10", "5,5"),
                line("PC-2000", "1", "A-1", "1", "0,3333"));

        assertThat(orders).extracting(o -> o.content().orderNumber()).containsExactly("PC-1001", "PC-2000");
        ParseResult.CsvOrder first = orders.getFirst();
        assertThat(first.company()).isEqualTo(Cnpj.parse("11222333000181"));
        assertThat(first.supplier()).isEqualTo(Cnpj.parse("12345678000195"));
        assertThat(first.supplierName()).isEqualTo("Fornecedor Exemplo Ltda");
        assertThat(first.lines()).containsExactly(2, 3);
        assertThat(first.content().issueDate()).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThat(first.content().expectedDeliveryDate()).isEqualTo(LocalDate.of(2026, 9, 30));
        assertThat(first.content().items()).extracting(i -> i.lineNumber(), i -> i.itemCode(), i -> i.totalAmount())
                .containsExactly(tuple(1, "A-1", new BigDecimal("55.00")), tuple(2, "B-2", new BigDecimal("45.00")));
        assertThat(first.content().totalAmount()).isEqualByComparingTo("100.00");
        assertThat(orders.get(1).content().totalAmount()).isEqualByComparingTo("0.33");
    }

    @Test
    void valuesAreNormalized() {
        ParseResult.CsvOrder order = orders(HEADER,
                " 11.222.333/0001-81 ; pc-0007 ;12.345.678/0001-95;  Fornecedor   Exemplo ;2026-09-01;;1; A-1 ;SEM GTIN;"
                        + "Parafuso   sextavado;und;10;5,50").getFirst();

        assertThat(order.content().orderNumber()).isEqualTo("PC-0007");
        assertThat(order.supplierName()).isEqualTo("Fornecedor Exemplo");
        assertThat(order.content().expectedDeliveryDate()).isNull();
        assertThat(order.content().items().getFirst().gtin()).isNull();
        assertThat(order.content().items().getFirst().itemCode()).isEqualTo("A-1");
        assertThat(order.content().items().getFirst().description()).isEqualTo("Parafuso sextavado");
        assertThat(order.content().items().getFirst().unit()).isEqualTo("UN");
    }

    @Test
    void aRuralProducerSupplierHasACpf() {
        ParseResult.CsvOrder order = orders(HEADER,
                line("PC-1", "1", "A", "1", "1").replace("12345678000195", "123.456.789-09")).getFirst();

        assertThat(order.supplier()).isEqualTo(new Cpf("12345678909"));
    }

    @Test
    void columnsMayComeInAnyOrderAndAnyCase() {
        List<ParseResult.CsvOrder> orders = orders(
                "Order_Number;COMPANY_CNPJ;supplier_cnpj;supplier_name;issue_date;expected_delivery_date;line_number;"
                        + "item_code;gtin;description;unit;quantity;unit_price",
                "PC-9;11222333000181;12345678000195;F;01/09/2026;;1;A;;Item;UN;1;2");

        assertThat(orders.getFirst().content().orderNumber()).isEqualTo("PC-9");
    }

    @Test
    void utf8WithBomAndWindows1252AreBothAccepted() {
        String text = HEADER + "\r\n" + line("PC-1", "1", "A", "1", "1").replace("Produto A", "Arruela de pressão");

        for (byte[] content : List.of(("﻿" + text).getBytes(StandardCharsets.UTF_8),
                text.getBytes(StandardCharsets.UTF_8), text.getBytes(Charset.forName("windows-1252")))) {
            ParseResult.PurchaseOrders result = (ParseResult.PurchaseOrders) parse(content);
            assertThat(result.orders().getFirst().content().items().getFirst().description())
                    .isEqualTo("Arruela de pressão");
        }
    }

    /** O Excel costuma deixar linhas só com separadores no fim e colunas vazias depois da última. */
    @Test
    void blankRowsAndTrailingEmptyCellsAreIgnored() {
        List<ParseResult.CsvOrder> orders = orders(HEADER + ";;",
                line("PC-1", "1", "A", "1", "1") + ";;",
                ";;;;;;;;;;;;",
                "",
                line("PC-2", "1", "A", "1", "1"));

        assertThat(orders).hasSize(2);
        assertThat(orders.get(1).lines()).containsExactly(5);
    }

    @Test
    void everyBadValueIsReportedWithItsRowAndColumn() {
        List<DocumentIssue> issues = issues(HEADER,
                line("PC-1", "1", "A", "1.000,00", "1"),
                line("PC-1", "0", "B", "1", "10.5"),
                "11222333000182;;12345678000190;;31/02/2026;amanhã;3;;;;;0;1,12345678901",
                line("PC-1", "4", "C", "1,00001", "-1"));

        assertThat(issues).extracting(DocumentIssue::lineNumber, DocumentIssue::field, DocumentIssue::code)
                .containsExactly(
                        tuple(2, "quantity", "INVALID_VALUE"),
                        tuple(3, "line_number", "INVALID_VALUE"),
                        tuple(3, "unit_price", "INVALID_VALUE"),
                        tuple(4, "company_cnpj", "INVALID_VALUE"),
                        tuple(4, "order_number", "REQUIRED_VALUE"),
                        tuple(4, "supplier_cnpj", "INVALID_VALUE"),
                        tuple(4, "supplier_name", "REQUIRED_VALUE"),
                        tuple(4, "issue_date", "INVALID_VALUE"),
                        tuple(4, "expected_delivery_date", "INVALID_VALUE"),
                        tuple(4, "item_code", "REQUIRED_VALUE"),
                        tuple(4, "description", "REQUIRED_VALUE"),
                        tuple(4, "unit", "REQUIRED_VALUE"),
                        tuple(4, "quantity", "INVALID_VALUE"),
                        tuple(4, "unit_price", "INVALID_VALUE"),
                        tuple(5, "quantity", "INVALID_VALUE"),
                        tuple(5, "unit_price", "INVALID_VALUE"));
    }

    /** CPF é dado pessoal e o resto é conteúdo do documento: a mensagem diz a coluna, não o valor. */
    @Test
    void messagesDoNotRepeatTheValueRead() {
        List<DocumentIssue> issues = issues(HEADER,
                "11222333000181;PC-1;123.456.789-00;F;SEGREDO;;1;A;;Item;UN;SEGREDO;1");

        assertThat(issues).isNotEmpty()
                .allSatisfy(i -> assertThat(i.message()).doesNotContain("SEGREDO").doesNotContain("123.456"));
    }

    @Test
    void valuesThatDoNotFitTheDatabaseAreRejected() {
        String tooLong = "X".repeat(61);
        List<DocumentIssue> issues = issues(HEADER,
                line(tooLong, "1", tooLong, "1", "1"),
                line("PC-2", "1", "A", "99999999999", "99999999999"));

        assertThat(issues).extracting(DocumentIssue::lineNumber, DocumentIssue::field)
                .containsExactly(tuple(2, "order_number"), tuple(2, "item_code"), tuple(3, "quantity"));
    }

    @ParameterizedTest
    @CsvSource({"supplier_cnpj, 11222333000181", "supplier_name, Outro nome", "issue_date, 02/09/2026",
            "expected_delivery_date, 01/10/2026"})
    void linesOfTheSameOrderMustAgree(String column, String value) {
        String[] second = line("PC-1", "2", "B", "1", "1").split(";", -1);
        second[List.of(HEADER.split(";")).indexOf(column)] = value;

        List<DocumentIssue> issues = issues(HEADER, line("PC-1", "1", "A", "1", "1"), String.join(";", second));

        assertThat(issues).extracting(DocumentIssue::lineNumber, DocumentIssue::field, DocumentIssue::code)
                .containsExactly(tuple(3, column, "INCONSISTENT_ORDER"));
    }

    @Test
    void theSameLineNumberTwiceInAnOrderIsRejected() {
        List<DocumentIssue> issues = issues(HEADER,
                line("PC-1", "1", "A", "1", "1"), line("pc-1", "1", "B", "1", "1"));

        assertThat(issues).extracting(DocumentIssue::lineNumber, DocumentIssue::field, DocumentIssue::code)
                .containsExactly(tuple(3, "line_number", "DUPLICATE_LINE"));
    }

    @Test
    void aMissingAnUnknownAndARepeatedColumnStopTheReading() {
        List<DocumentIssue> issues = issues(HEADER.replace(";gtin;", ";ean;") + ";unit",
                line("PC-1", "1", "A", "x", "1"));

        assertThat(issues).extracting(DocumentIssue::lineNumber, DocumentIssue::code)
                .containsOnly(tuple(1, "CSV_HEADER"));
        assertThat(issues).extracting(DocumentIssue::message)
                .containsExactly("A coluna na posição 9 não faz parte do modelo.",
                        "A coluna 'unit' aparece mais de uma vez.", "Falta a coluna 'gtin'.");
    }

    @Test
    void aValueBeyondTheHeaderIsAnError() {
        assertThat(issues(HEADER, line("PC-1", "1", "A", "1", "1") + ";sobra"))
                .extracting(DocumentIssue::lineNumber, DocumentIssue::code).containsExactly(tuple(2, "EXTRA_VALUE"));
    }

    @Test
    void anEmptyFileAndAHeaderAloneHaveNothingToImport() {
        assertThat(issues("", "")).extracting(DocumentIssue::code).containsExactly("CSV_EMPTY");
        assertThat(issues(HEADER, ";;;")).extracting(DocumentIssue::code).containsExactly("CSV_EMPTY");
    }

    @Test
    void brokenQuotingIsReported() {
        assertThat(issues(HEADER, "\"11222333000181\"x;PC-1", "a;b"))
                .extracting(DocumentIssue::code).containsExactly("CSV_MALFORMED");
    }

    private static String line(String order, String line, String code, String quantity, String price) {
        return "11222333000181;" + order + ";12345678000195;Fornecedor Exemplo Ltda;01/09/2026;30/09/2026;" + line
                + ";" + code + ";7890000000017;Produto " + code + ";UN;" + quantity + ";" + price;
    }

    private List<ParseResult.CsvOrder> orders(String... lines) {
        ParseResult result = parse(String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
        assertThat(result).isInstanceOf(ParseResult.PurchaseOrders.class);
        return ((ParseResult.PurchaseOrders) result).orders();
    }

    private List<DocumentIssue> issues(String... lines) {
        ParseResult result = parse(String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
        assertThat(result).isInstanceOf(ParseResult.Rejected.class);
        return ((ParseResult.Rejected) result).issues();
    }

    private ParseResult parse(byte[] content) {
        return parser.parse(new ByteArrayInputStream(content));
    }
}
