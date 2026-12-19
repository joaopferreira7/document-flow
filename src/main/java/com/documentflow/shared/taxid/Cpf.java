package com.documentflow.shared.taxid;

import java.util.regex.Pattern;

/** CPF: 11 dígitos, os 2 últimos verificadores (módulo 11). Dado pessoal: nunca vai para log. */
public record Cpf(String value) implements TaxId {

    private static final Pattern SHAPE = Pattern.compile("[0-9]{11}");

    public Cpf {
        if (!isValid(value)) {
            throw new IllegalArgumentException("CPF inválido");
        }
    }

    public static boolean isValid(String value) {
        return value != null && SHAPE.matcher(value).matches()
                && value.chars().distinct().count() > 1
                && value.charAt(9) - '0' == digit(value, 9)
                && value.charAt(10) - '0' == digit(value, 10);
    }

    private static int digit(String value, int length) {
        int sum = 0;
        for (int i = 0; i < length; i++) {
            sum += (value.charAt(i) - '0') * (length + 1 - i);
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }

    @Override
    public Type type() {
        return Type.CPF;
    }

    /** 123.456.789-09 */
    @Override
    public String formatted() {
        return value.substring(0, 3) + "." + value.substring(3, 6) + "." + value.substring(6, 9) + "-"
                + value.substring(9);
    }

    /** Sem o número: um {@code toString} acaba em log ou em mensagem de erro. */
    @Override
    public String toString() {
        return "CPF ***";
    }
}
