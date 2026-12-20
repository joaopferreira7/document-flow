package com.documentflow.ingestion.parser.csv;

import com.documentflow.ingestion.parser.Issues;
import com.documentflow.ingestion.parser.Normalizer;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

/**
 * Do arquivo às linhas: codificação, separador e cabeçalho. O número da linha é o que aparece na
 * planilha, com o cabeçalho na linha 1.
 */
final class CsvFile {

    private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");

    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder()
            .setDelimiter(';')
            // a linha em branco conta na numeração da planilha; ela é pulada aqui, não pela biblioteca
            .setIgnoreEmptyLines(false)
            .get();

    private CsvFile() {
    }

    /** As linhas de dados, ou vazio se o arquivo não pode ser lido; o motivo fica em {@code issues}. */
    static List<CsvRow> read(InputStream content, CsvTemplate template, Issues issues) {
        try (CSVParser parser = FORMAT.parse(new StringReader(decode(content.readAllBytes())))) {
            List<String> header = null;
            List<CsvRow> rows = new ArrayList<>();
            for (CSVRecord record : parser) {
                int line = Math.toIntExact(record.getRecordNumber());
                if (header == null) {
                    header = header(record, template, issues);
                    if (header == null) {
                        return List.of();
                    }
                } else if (!blank(record)) {
                    rows.add(row(record, line, header, issues));
                }
            }
            if (rows.isEmpty()) {
                issues.add("CSV_EMPTY", null, null, "O arquivo não tem nenhuma linha para importar.");
            }
            return rows;
        } catch (IOException | UncheckedIOException e) {
            // o conteúdo já está em memória: o que falha aqui é o formato
            issues.add("CSV_MALFORMED", null, null,
                    "O arquivo não é um CSV válido. Confira as aspas: um campo entre aspas termina no separador.");
            return List.of();
        }
    }

    /** UTF-8, com ou sem BOM; se não for, Windows-1252, que é o que o Excel grava no Brasil. */
    private static String decode(byte[] content) {
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
        } catch (CharacterCodingException e) {
            text = new String(content, WINDOWS_1252);
        }
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    /** Os nomes das colunas na ordem do arquivo, ou {@code null} se o cabeçalho não é o do modelo. */
    private static List<String> header(CSVRecord record, CsvTemplate template, Issues issues) {
        List<String> names = new ArrayList<>();
        record.forEach(cell -> names.add(cell.strip().toLowerCase(Locale.ROOT)));
        // o Excel acrescenta colunas vazias depois da última
        while (!names.isEmpty() && names.getLast().isEmpty()) {
            names.removeLast();
        }
        if (names.size() == 1 && (names.getFirst().contains(",") || names.getFirst().contains("\t"))) {
            issues.add("CSV_HEADER", null, 1, "Use ponto e vírgula (;) como separador das colunas.");
            return null;
        }
        if (names.isEmpty()) {
            issues.add("CSV_EMPTY", null, null, "O arquivo não tem nenhuma linha para importar.");
            return null;
        }
        boolean valid = true;
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            // o nome desconhecido não é repetido: num arquivo sem cabeçalho ele é um dado
            if (!template.columns().contains(name)) {
                issues.add("CSV_HEADER", null, 1, "A coluna na posição " + (i + 1) + " não faz parte do modelo.");
                valid = false;
            } else if (seen.contains(name)) {
                issues.add("CSV_HEADER", name, 1, "A coluna '" + name + "' aparece mais de uma vez.");
                valid = false;
            }
            seen.add(name);
        }
        for (String column : template.columns()) {
            if (!names.contains(column)) {
                issues.add("CSV_HEADER", column, 1, "Falta a coluna '" + column + "'.");
                valid = false;
            }
        }
        return valid ? names : null;
    }

    private static CsvRow row(CSVRecord record, int line, List<String> header, Issues issues) {
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i < record.size(); i++) {
            String value = Normalizer.text(record.get(i));
            if (value == null) {
                continue;
            }
            if (i < header.size()) {
                values.put(header.get(i), value);
            } else {
                issues.add("EXTRA_VALUE", null, line, "A linha tem mais valores do que o cabeçalho.");
                break;
            }
        }
        return new CsvRow(line, values, issues);
    }

    private static boolean blank(CSVRecord record) {
        for (String value : record) {
            if (Normalizer.text(value) != null) {
                return false;
            }
        }
        return true;
    }
}
