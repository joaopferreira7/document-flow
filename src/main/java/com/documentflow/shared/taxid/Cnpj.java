package com.documentflow.shared.taxid;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * CNPJ numérico ou alfanumérico (Instrução Normativa RFB 2.229/2024, válido desde julho de 2026).
 * As 12 primeiras posições aceitam 0-9 e A-Z; os 2 dígitos verificadores continuam numéricos.
 * Cada caractere vale seu código ASCII menos 48, e o cálculo segue o módulo 11 de sempre.
 */
public record Cnpj(String value) implements TaxId {

    private static final Pattern SHAPE = Pattern.compile("[0-9A-Z]{12}[0-9]{2}");
    private static final int[] W1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
    private static final int[] W2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};

    public Cnpj {
        if (!isValid(value)) {
            throw new IllegalArgumentException("CNPJ inválido");
        }
    }

    /** Aceita com ou sem pontuação e em minúsculas; devolve só os 14 caracteres. */
    public static Cnpj parse(String input) {
        if (input == null) {
            throw new IllegalArgumentException("CNPJ inválido");
        }
        return new Cnpj(normalize(input));
    }

    public static String normalize(String input) {
        return input.replaceAll("[.\\-/\\s]", "").toUpperCase(Locale.ROOT);
    }

    public static boolean isValid(String value) {
        if (value == null || !SHAPE.matcher(value).matches()) {
            return false;
        }
        if (value.chars().distinct().count() == 1) {
            return false;
        }
        int d1 = digit(value, W1);
        int d2 = digit(value, W2);
        return value.charAt(12) - '0' == d1 && value.charAt(13) - '0' == d2;
    }

    private static int digit(String value, int[] weights) {
        int sum = 0;
        for (int i = 0; i < weights.length; i++) {
            sum += (value.charAt(i) - 48) * weights[i];
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }

    @Override
    public Type type() {
        return Type.CNPJ;
    }

    /** 12.ABC.345/01DE-35 */
    @Override
    public String formatted() {
        return value.substring(0, 2) + "." + value.substring(2, 5) + "." + value.substring(5, 8) + "/"
                + value.substring(8, 12) + "-" + value.substring(12);
    }

    @Override
    public String toString() {
        return formatted();
    }
}
