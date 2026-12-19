package com.documentflow.ingestion.parser.nfe;

import static com.documentflow.support.NfeXml.replace;
import static org.assertj.core.api.Assertions.assertThat;

import com.documentflow.document.DocumentIssue;
import com.documentflow.ingestion.parser.ParseResult;
import com.documentflow.shared.taxid.AccessKey;
import com.documentflow.support.NfeXml;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class NfeCancellationParserTest {

    private static final String KEY = new NfeXml().key();

    private final NfeCancellationParser parser = new NfeCancellationParser(false);

    @Test
    void readsTheKeyAndTheDateAndProtocolOfTheRegistration() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/fixtures/nfe/cancelamento.xml")) {
            assertThat(parser.parse(in)).isEqualTo(new ParseResult.Cancellation(
                    new AccessKey("35260912345678000195550010000010421202609103"),
                    Instant.parse("2026-09-11T12:00:05Z"), "135260000009999"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"136", "155"})
    void acceptsTheOtherRegisteredStatuses(String status) {
        assertThat(parse(replace(valid(), "<cStat>135</cStat>", "<cStat>" + status + "</cStat>")))
                .isInstanceOf(ParseResult.Cancellation.class);
    }

    @Test
    void theKeyInTheRegistrationIsOptional() {
        assertThat(parse(replace(valid(), "<cStat>135</cStat><chNFe>" + KEY + "</chNFe>", "<cStat>135</cStat>")))
                .isInstanceOf(ParseResult.Cancellation.class);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "<tpEvento>110111</tpEvento>|<tpEvento>110110</tpEvento>|UNSUPPORTED_EVENT|evento/infEvento/tpEvento",
            "<tpAmb>1</tpAmb><chNFe>|<tpAmb>2</tpAmb><chNFe>|TEST_ENVIRONMENT|evento/infEvento/tpAmb",
            "<cStat>135</cStat>|<cStat>573</cStat>|EVENT_NOT_REGISTERED|retEvento/infEvento/cStat",
            "<nProt>135260000009999</nProt>|<nProt>1</nProt>|INVALID_FIELD|retEvento/infEvento/nProt",
            "<nProt>135260000009999</nProt>|<nProt/>|MISSING_FIELD|retEvento/infEvento/nProt",
            "<dhRegEvento>2026|<dhRegEvento>26|INVALID_FIELD|retEvento/infEvento/dhRegEvento"})
    void refusesWithOneReason(String from, String to, String code, String field) {
        assertOnly(replace(valid(), from, to), code, field);
    }

    @Test
    void acceptsTheTestEnvironmentOnlyIfConfigured() {
        String xml = replace(valid(), "<tpAmb>1</tpAmb>", "<tpAmb>2</tpAmb>");

        assertThat(new NfeCancellationParser(true).parse(stream(xml))).isInstanceOf(ParseResult.Cancellation.class);
    }

    @Test
    void refusesAnInvalidKey() {
        char other = KEY.endsWith("0") ? '1' : '0';

        assertOnly(NfeXml.cancellation(KEY.substring(0, 43) + other), "INVALID_FIELD", "evento/infEvento/chNFe");
    }

    @Test
    void refusesAConsumerInvoice() {
        // a chave da nota padrão com modelo 65 e o dígito verificador refeito
        assertOnly(NfeXml.cancellation("35260912345678000195650010000010421876543215"),
                "UNSUPPORTED_MODEL", "evento/infEvento/chNFe");
    }

    @Test
    void refusesTheRegistrationOfAnotherInvoice() {
        String other = new NfeXml().number(7).key();

        assertOnly(replace(valid(), "<cStat>135</cStat><chNFe>" + KEY, "<cStat>135</cStat><chNFe>" + other),
                "PROTOCOL_MISMATCH", "retEvento/infEvento/chNFe");
    }

    @Test
    void listsEveryMissingField() {
        assertThat(((ParseResult.Rejected) parse("<procEventoNFe/>")).issues()).extracting(DocumentIssue::field)
                .containsExactlyInAnyOrder("evento/infEvento/tpEvento", "evento/infEvento/tpAmb",
                        "evento/infEvento/chNFe", "retEvento/infEvento/cStat", "retEvento/infEvento/dhRegEvento",
                        "retEvento/infEvento/nProt");
    }

    @Test
    void refusesADoctype() {
        assertOnly(replace(valid(), "?><procEventoNFe", "?><!DOCTYPE procEventoNFe><procEventoNFe"),
                "DOCTYPE_NOT_ALLOWED", null);
    }

    private static String valid() {
        return NfeXml.cancellation(KEY);
    }

    private ParseResult parse(String xml) {
        return parser.parse(stream(xml));
    }

    private static InputStream stream(String xml) {
        return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
    }

    private void assertOnly(String xml, String code, String field) {
        assertThat(parse(xml)).isInstanceOfSatisfying(ParseResult.Rejected.class, rejected ->
                assertThat(rejected.issues()).singleElement().satisfies(issue -> {
                    assertThat(issue.code()).isEqualTo(code);
                    assertThat(issue.field()).isEqualTo(field);
                }));
    }
}
