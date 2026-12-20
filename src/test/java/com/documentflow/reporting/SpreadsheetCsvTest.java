package com.documentflow.reporting;

import static org.assertj.core.api.Assertions.assertThat;

import com.documentflow.reporting.application.SpreadsheetCsv;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** O CSV é aberto no Excel: nada que veio de um documento pode virar fórmula. */
class SpreadsheetCsvTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "=1+1", "=HYPERLINK(\"http://exemplo.invalid\";\"clique\")", "+55 11 99999-0000", "-1+1", "-", "@SUM(A1)",
        "\t=1", "\r=1", "\n=1", "\uFF1D1+1", "\uFF0B1", "\uFF0D1", "\uFF20SUM"
    })
    void whatASpreadsheetWouldRunGetsAnApostrophe(String cell) {
        assertThat(SpreadsheetCsv.safe(cell)).isEqualTo("'" + cell);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "-10", "-10,00", "-10.50", "1000.00", "Fornecedor = Ltda", "PC-1001", "12.345.678/0001-95", "", " =1"
    })
    void numbersAndOrdinaryTextStayAsTheyAre(String cell) {
        assertThat(SpreadsheetCsv.safe(cell)).isEqualTo(cell);
    }

    @Test
    void anAbsentValueIsAnEmptyCell() {
        assertThat(SpreadsheetCsv.safe(null)).isEmpty();
    }

    /** Separador, aspas e quebra de linha dentro de um valor não podem abrir uma célula nova. */
    @Test
    void theFileOpensInTheBrazilianExcelAndEachValueStaysInItsCell() throws IOException {
        byte[] file = SpreadsheetCsv.write(List.of("fornecedor", "esperado"),
                List.of(Arrays.asList("Nome \"com\" aspas;=1+1\nsegunda linha", null)));

        String text = new String(file, StandardCharsets.UTF_8);
        assertThat(text).startsWith("\uFEFF\"fornecedor\";\"esperado\"\r\n");
        List<CSVRecord> records = CSVFormat.DEFAULT.builder().setDelimiter(';').get()
                .parse(new StringReader(text.substring(1))).getRecords();
        assertThat(records).hasSize(2);
        assertThat(records.get(1).toList()).containsExactly("Nome \"com\" aspas;=1+1\nsegunda linha", "");
    }
}
