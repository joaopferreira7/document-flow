package com.documentflow.ingestion.parser.csv;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.documentflow.document.DocumentIssue;
import com.documentflow.ingestion.parser.ParseResult;
import com.documentflow.records.PaymentContent;
import com.documentflow.shared.taxid.AccessKey;
import com.documentflow.shared.taxid.Cnpj;
import com.documentflow.support.NfeXml;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class PaymentCsvParserTest {

    private static final String HEADER =
            "company_cnpj;external_reference;supplier_cnpj;payment_date;amount;invoice_access_key;invoice_number";

    private final PaymentCsvParser parser = new PaymentCsvParser();

    @Test
    void eachLineIsAPayment() {
        String key = new NfeXml().key();
        String spaced = key.replaceAll("(.{4})", "$1 ");

        List<ParseResult.CsvPayment> payments = payments(HEADER,
                "11.222.333/0001-81; TED-1 ;12.345.678/0001-95;10/10/2026;60,00;" + spaced + ";",
                "11222333000181;TED-2;12345678000195;2026-11-10;40;;000001042",
                "11222333000181;TED-3;12345678000195;10/11/2026;0,01;;");

        assertThat(payments).extracting(ParseResult.CsvPayment::line).containsExactly(2, 3, 4);
        assertThat(payments.getFirst().company()).isEqualTo(Cnpj.parse("11222333000181"));
        assertThat(payments.getFirst().supplier()).isEqualTo(Cnpj.parse("12345678000195"));
        assertThat(payments).extracting(ParseResult.CsvPayment::content).containsExactly(
                new PaymentContent("TED-1", LocalDate.of(2026, 10, 10), new BigDecimal("60.00"),
                        new AccessKey(key), null),
                new PaymentContent("TED-2", LocalDate.of(2026, 11, 10), new BigDecimal("40.00"), null, 1042),
                new PaymentContent("TED-3", LocalDate.of(2026, 11, 10), new BigDecimal("0.01"), null, null));
    }

    @Test
    void theReferenceCannotRepeatForTheSameCompany() {
        List<DocumentIssue> issues = issues(HEADER,
                line("TED-1", "10", "", ""),
                line("TED-1", "20", "", ""));

        assertThat(issues).extracting(DocumentIssue::lineNumber, DocumentIssue::field, DocumentIssue::code)
                .containsExactly(tuple(3, "external_reference", "DUPLICATE_REFERENCE"));
    }

    @Test
    void everyBadValueIsReportedWithItsRowAndColumn() {
        String key = new NfeXml().key();
        String wrongDigit = key.substring(0, 43) + (key.charAt(43) == '0' ? '1' : '0');

        List<DocumentIssue> issues = issues(HEADER,
                line("TED-1", "0", wrongDigit, "8.812"),
                line("", "1,234", "", "0"),
                "x;TED-3;x;32/01/2026;;;");

        assertThat(issues).extracting(DocumentIssue::lineNumber, DocumentIssue::field, DocumentIssue::code)
                .containsExactly(
                        tuple(2, "amount", "INVALID_VALUE"),
                        tuple(2, "invoice_access_key", "INVALID_VALUE"),
                        tuple(2, "invoice_number", "INVALID_VALUE"),
                        tuple(3, "external_reference", "REQUIRED_VALUE"),
                        tuple(3, "amount", "INVALID_VALUE"),
                        tuple(3, "invoice_number", "INVALID_VALUE"),
                        tuple(4, "company_cnpj", "INVALID_VALUE"),
                        tuple(4, "supplier_cnpj", "INVALID_VALUE"),
                        tuple(4, "payment_date", "INVALID_VALUE"),
                        tuple(4, "amount", "REQUIRED_VALUE"));
        assertThat(issues).allSatisfy(i -> assertThat(i.message()).doesNotContain(wrongDigit));
    }

    private static String line(String reference, String amount, String key, String number) {
        return "11222333000181;" + reference + ";12345678000195;10/10/2026;" + amount + ";" + key + ";" + number;
    }

    private List<ParseResult.CsvPayment> payments(String... lines) {
        ParseResult result = parse(lines);
        assertThat(result).isInstanceOf(ParseResult.Payments.class);
        return ((ParseResult.Payments) result).payments();
    }

    private List<DocumentIssue> issues(String... lines) {
        ParseResult result = parse(lines);
        assertThat(result).isInstanceOf(ParseResult.Rejected.class);
        return ((ParseResult.Rejected) result).issues();
    }

    private ParseResult parse(String... lines) {
        return parser.parse(new ByteArrayInputStream(String.join("\n", lines).getBytes(StandardCharsets.UTF_8)));
    }
}
