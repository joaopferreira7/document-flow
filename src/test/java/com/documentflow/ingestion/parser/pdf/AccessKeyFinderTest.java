package com.documentflow.ingestion.parser.pdf;

import static com.documentflow.support.PdfFiles.grouped;
import static org.assertj.core.api.Assertions.assertThat;

import com.documentflow.shared.taxid.AccessKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AccessKeyFinderTest {

    private static final String KEY = "35260912345678000195550010000010421202609103";
    private static final String SECOND = "35260912345678000195550010000010431202609100";
    /** CNPJ do emitente com letras. */
    private static final String ALPHANUMERIC = "3526091A2B3C4D000179550010000000071202609100";
    private static final String CONSUMER = "35260912345678000195650010000010421202609106";

    @Test
    void readsTheKeyPrintedInGroupsOfFourOrRunTogether() {
        assertThat(values("CHAVE DE ACESSO\n" + grouped(KEY) + "\nProtocolo")).containsExactly(KEY);
        assertThat(values("Chave: " + KEY + ".")).containsExactly(KEY);
        assertThat(values(grouped(KEY).replace(" ", "  "))).containsExactly(KEY);
        assertThat(values(grouped(KEY).replace(' ', '\u00A0'))).containsExactly(KEY);
    }

    @Test
    void aWordOfFourLettersBeforeTheKeyDoesNotHideIt() {
        assertThat(values("NOTA " + grouped(KEY) + " SAIU")).containsExactly(KEY);
    }

    @Test
    void theSameKeyOnEveryPageCountsOnce() {
        assertThat(values(grouped(KEY) + "\nfolha 2\n" + grouped(KEY))).containsExactly(KEY);
    }

    @Test
    void differentKeysAreAllReturned() {
        assertThat(values(grouped(KEY) + "\nreferente a " + grouped(SECOND))).containsExactly(KEY, SECOND);
    }

    @Test
    void acceptsTheAlphanumericCnpj() {
        assertThat(values(grouped(ALPHANUMERIC))).containsExactly(ALPHANUMERIC);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "35260912345678000195550010000010421202609104",
        "35261312345678000195550010000010421202609104",
        "9" + KEY,
        KEY + "7",
        "23793.38128 60007.827136 94000.063305 9 75520000010000",
        "3526 0912 3456 7800 0195 5500 1000 0010 4212 0260",
        ""
    })
    void whatIsNotAKeyIsIgnored(String text) {
        assertThat(values(text)).isEmpty();
    }

    @Test
    void theModelIsLeftToTheCaller() {
        assertThat(AccessKeyFinder.find(grouped(CONSUMER))).singleElement()
                .satisfies(k -> assertThat(k.model()).isEqualTo("65"));
    }

    private static java.util.List<String> values(String text) {
        return AccessKeyFinder.find(text).stream().map(AccessKey::value).toList();
    }
}
