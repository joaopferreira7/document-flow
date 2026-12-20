package com.documentflow.ingestion.parser.csv;

import com.documentflow.ingestion.parser.Issues;
import java.util.Map;
import java.util.function.Function;

/** Uma linha de dados. Os valores já vêm sem espaços sobrando; o que está vazio não está no mapa. */
record CsvRow(int line, Map<String, String> values, Issues issues) {

    /**
     * O valor convertido, ou {@code null} depois de registrar o problema.
     *
     * @param converter lança {@link IllegalArgumentException} no que não serve
     * @param expected  o que a coluna aceita; vai para a mensagem no lugar do valor lido, que pode ser
     *                  um CPF
     */
    <T> T required(String column, Function<String, T> converter, String expected) {
        if (!values.containsKey(column)) {
            issues.add("REQUIRED_VALUE", column, line, "A coluna '" + column + "' é obrigatória.");
            return null;
        }
        return optional(column, converter, expected);
    }

    /** {@code null} se a coluna está vazia ou se o valor não serve. */
    <T> T optional(String column, Function<String, T> converter, String expected) {
        String value = values.get(column);
        if (value == null) {
            return null;
        }
        try {
            return converter.apply(value);
        } catch (IllegalArgumentException e) {
            invalid(column, expected);
            return null;
        }
    }

    void invalid(String column, String expected) {
        issues.add("INVALID_VALUE", column, line, "Valor inválido na coluna '" + column + "': " + expected + ".");
    }
}
