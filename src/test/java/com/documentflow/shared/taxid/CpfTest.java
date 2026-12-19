package com.documentflow.shared.taxid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class CpfTest {

    @Test
    void acceptsAValidNumberAndFormatsIt() {
        assertThat(new Cpf("12345678909").formatted()).isEqualTo("123.456.789-09");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "12345678919",      // primeiro dígito errado
            "12345678908",      // segundo dígito errado
            "11111111111",      // todos iguais passam no cálculo, mas não existem
            "1234567890",
            "123.456.789-09"})
    void rejectsInvalidValues(String value) {
        assertThat(Cpf.isValid(value)).isFalse();
        assertThatThrownBy(() -> new Cpf(value)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theNumberDoesNotLeakThroughToString() {
        assertThat(new Cpf("12345678909")).asString().doesNotContain("123");
    }
}
