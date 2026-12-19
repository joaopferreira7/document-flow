package com.documentflow.shared.taxid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class AccessKeyTest {

    /** As duas chaves foram montadas por um programa à parte, com outra implementação do dígito. */
    private static final String NUMERIC = "35260912345678000195550010000010421202609103";
    private static final String ALPHANUMERIC = "3526091A2B3C4D000179550010000000071202609100";

    @Test
    void acceptsNumericAndAlphanumericKeys() {
        var key = new AccessKey(NUMERIC);

        assertThat(key.issuer()).isEqualTo("12345678000195");
        assertThat(key.model()).isEqualTo("55");
        assertThat(new AccessKey(ALPHANUMERIC).issuer()).isEqualTo("1A2B3C4D000179");
    }

    @Test
    void acceptsTheKeyAsItIsPrintedOnTheDanfe() {
        assertThat(AccessKey.parse(" 3526 091a 2b3c 4d00 0179 5500 1000 0000 0712 0260 9100 ").value())
                .isEqualTo(ALPHANUMERIC);
    }

    @Test
    void noticesAnySingleWrongDigit() {
        assertThat(IntStream.range(0, 44).mapToObj(i -> {
            char other = NUMERIC.charAt(i) == '9' ? '0' : (char) (NUMERIC.charAt(i) + 1);
            return NUMERIC.substring(0, i) + other + NUMERIC.substring(i + 1);
        })).noneMatch(AccessKey::isValid);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "3526091234567800019555001000001042120260910",      // 43 posições
            "352609123456780001955500100000104212026091030",    // 45
            "A5260912345678000195550010000010421202609103",     // letra fora do CNPJ
            "3526091a2b3c4d000179550010000000071202609100"})    // minúsculas só por parse()
    void rejectsTheWrongShape(String value) {
        assertThat(AccessKey.isValid(value)).isFalse();
        assertThatThrownBy(() -> new AccessKey(value)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theKeyDoesNotLeakThroughToString() {
        assertThat(new AccessKey(NUMERIC)).asString().doesNotContain("3526");
    }
}
