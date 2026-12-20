package com.documentflow.reporting.application;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.QuoteMode;

/**
 * CSV para abrir numa planilha: UTF-8 com BOM e ponto e vírgula, como o Excel em português espera. O
 * conteúdo veio de documentos de terceiros, e uma planilha executa a célula que começa como fórmula;
 * essas ganham um apóstrofo, que as mantém como texto (injeção de fórmula).
 */
public final class SpreadsheetCsv {

    /** Com vírgula ou ponto decimal: um valor negativo não é uma fórmula. */
    private static final Pattern NUMBER = Pattern.compile("-?[0-9]+([.,][0-9]+)?");
    /** As formas de largura total também são lidas como o sinal em algumas configurações. */
    private static final String FORMULA_STARTS = "=+-@\t\r\n\uFF1D\uFF0B\uFF0D\uFF20";

    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder()
            .setDelimiter(';')
            // tudo entre aspas: nenhum valor abre uma célula nova, seja qual for o separador de quem abrir
            .setQuoteMode(QuoteMode.ALL)
            .get();

    private SpreadsheetCsv() {
    }

    public static String safe(String cell) {
        if (cell == null || cell.isEmpty()) {
            return "";
        }
        if (FORMULA_STARTS.indexOf(cell.charAt(0)) < 0 || NUMBER.matcher(cell).matches()) {
            return cell;
        }
        return "'" + cell;
    }

    /** Toda célula passa por {@link #safe}. */
    public static byte[] write(List<String> header, List<List<String>> rows) {
        StringWriter text = new StringWriter().append('\uFEFF');
        try (CSVPrinter printer = new CSVPrinter(text, FORMAT)) {
            printer.printRecord(header.stream().map(SpreadsheetCsv::safe));
            for (List<String> row : rows) {
                printer.printRecord(row.stream().map(SpreadsheetCsv::safe));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }
}
