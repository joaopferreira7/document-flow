package com.documentflow.shared.taxid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CnpjTest {

    @Test
    void acceptsTheNumericFormat() {
        assertThat(Cnpj.parse("11.222.333/0001-81").value()).isEqualTo("11222333000181");
    }

    @Test
    void acceptsTheAlphanumericFormatFromTheReceitaExample() {
        var cnpj = Cnpj.parse("12.ABC.345/01DE-35");

        assertThat(cnpj.value()).isEqualTo("12ABC34501DE35");
        assertThat(cnpj.formatted()).isEqualTo("12.ABC.345/01DE-35");
    }

    @Test
    void acceptsLowercaseLettersAndNormalizesThem() {
        assertThat(Cnpj.parse("12abc34501de35").value()).isEqualTo("12ABC34501DE35");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "11222333000182",   // segundo dígito errado
            "12ABC34501DE36",   // alfanumérico com dígito errado
            "12ABC34501DEA5",   // letra na posição do dígito verificador
            "00000000000000",   // todos iguais passam no cálculo, mas não existem
            "1122233300018",    // 13 caracteres
            "11.222.333/0001-8X",
            ""
    })
    void rejectsInvalidValues(String value) {
        assertThat(Cnpj.isValid(Cnpj.normalize(value))).isFalse();
        assertThatThrownBy(() -> Cnpj.parse(value)).isInstanceOf(IllegalArgumentException.class);
    }
}
