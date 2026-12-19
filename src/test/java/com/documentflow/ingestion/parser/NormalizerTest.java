package com.documentflow.ingestion.parser;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class NormalizerTest {

    @Test
    void collapsesEverySortOfSpace() {
        assertThat(Normalizer.text("\n  Parafuso\u00a0 sextavado\t M8 \u3000")).isEqualTo("Parafuso sextavado M8");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "\u00a0\n"})
    void blankBecomesNull(String blank) {
        assertThat(Normalizer.text(blank)).isNull();
        assertThat(Normalizer.unit(blank)).isNull();
        assertThat(Normalizer.orderNumber(blank)).isNull();
        assertThat(Normalizer.gtin(blank)).isNull();
    }

    @ParameterizedTest
    @CsvSource({"und, UN", "Unid, UN", "UNIDADE, UN", "un, UN", "uni, UN", "kg, KG", "'m 2', M2", "cx12, CX12"})
    void unitsAreUppercaseWithoutSpacesAndWithoutSynonyms(String raw, String expected) {
        assertThat(Normalizer.unit(raw)).isEqualTo(expected);
    }

    @Test
    void orderNumbersKeepTheirLeadingZeros() {
        assertThat(Normalizer.orderNumber(" 000pc-42 ")).isEqualTo("000PC-42");
    }

    @ParameterizedTest
    @ValueSource(strings = {"7890000000017", "17890000000014", "036000291452", "96385074"})
    void keepsAValidBarcode(String gtin) {
        assertThat(Normalizer.gtin(gtin)).isEqualTo(gtin);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "SEM GTIN",
            "7890000000018",        // dígito errado
            "0000000000000",        // o dígito confere, mas não identifica nada
            "789000000001",         // 12 posições, dígito errado
            "78900000000"})
    void discardsABarcodeThatWouldNotIdentifyTheProduct(String gtin) {
        assertThat(Normalizer.gtin(gtin)).isNull();
    }
}
