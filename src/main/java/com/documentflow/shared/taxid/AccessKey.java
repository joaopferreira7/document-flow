package com.documentflow.shared.taxid;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Chave de acesso da NF-e, 44 posições: UF (2), ano e mês (4), emitente (14), modelo (2), série (3),
 * número (9), tipo de emissão (1), código numérico (8) e dígito verificador (1).
 *
 * <p>O emitente pode ter letras, porque o CNPJ pode. O dígito verificador é o módulo 11 com o valor
 * ASCII menos 48 de cada caractere, como no {@link Cnpj}.
 */
public record AccessKey(String value) {

    public static final String MODEL_NFE = "55";

    private static final Pattern SHAPE = Pattern.compile("[0-9]{6}[0-9A-Z]{12}[0-9]{26}");

    public AccessKey {
        if (!isValid(value)) {
            throw new IllegalArgumentException("Chave de acesso inválida");
        }
    }

    /** Aceita os espaços com que o DANFE imprime a chave e letras minúsculas. */
    public static AccessKey parse(String input) {
        return new AccessKey(input.replaceAll("\\s", "").toUpperCase(Locale.ROOT));
    }

    public static boolean isValid(String value) {
        return value != null && SHAPE.matcher(value).matches() && value.charAt(43) - '0' == checkDigit(value);
    }

    /** Pesos de 2 a 9, repetidos da direita para a esquerda sobre as 43 primeiras posições. */
    private static int checkDigit(String key) {
        int sum = 0;
        int weight = 2;
        for (int i = 42; i >= 0; i--) {
            sum += (key.charAt(i) - 48) * weight;
            weight = weight == 9 ? 2 : weight + 1;
        }
        int rest = sum % 11;
        return rest < 2 ? 0 : 11 - rest;
    }

    /** 14 posições: um CNPJ, ou um CPF completado com zeros à esquerda. */
    public String issuer() {
        return value.substring(6, 20);
    }

    /** {@link #MODEL_NFE} ou 65, que é a nota de consumidor. */
    public String model() {
        return value.substring(20, 22);
    }

    /** Sem o número: quando o emitente é pessoa física, a chave contém o CPF dele. */
    @Override
    public String toString() {
        return "chave de acesso ***";
    }
}
