package com.documentflow.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.documentflow.document.application.FileNames;
import com.documentflow.shared.error.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FileNamesTest {

    @ParameterizedTest
    @ValueSource(strings = {"nota.xml", "nota NF 8.812 ção.pdf", "PEDIDOS (final) [2].csv", "..nota.xml"})
    void acceptsOrdinaryNames(String name) {
        assertThat(FileNames.validate(name)).isEqualTo(name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"../../etc/nota.xml", "..\\..\\windows\\nota.xml", "C:\\tmp\\nota.xml", "/etc/passwd",
            "nota\r\nSet-Cookie: a=1.xml", "nota\u0000.xml", "nota\u202Efdp.xml", "", "   ", ".", ".."})
    void refusesNamesThatNoNormalUploadWouldSend(String name) {
        assertThatThrownBy(() -> FileNames.validate(name)).isInstanceOf(ApiException.class);
    }

    @Test
    void refusesMissingAndTooLongNames() {
        assertThatThrownBy(() -> FileNames.validate(null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> FileNames.validate("a".repeat(252) + ".xml")).isInstanceOf(ApiException.class);
        assertThat(FileNames.validate("a".repeat(251) + ".xml")).hasSize(255);
    }

    @Test
    void readsTheExtensionInLowerCase() {
        assertThat(FileNames.extension("CANCELA.XML")).isEqualTo("xml");
        assertThat(FileNames.extension("sem-extensao")).isEmpty();
        assertThat(FileNames.extension(".xml")).isEmpty();
    }
}
