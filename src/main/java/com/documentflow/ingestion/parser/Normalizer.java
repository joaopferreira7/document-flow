package com.documentflow.ingestion.parser;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Regras de docs/DATABASE.md, seção 5, as mesmas para XML e CSV. Vazio sempre vira {@code null}. */
public final class Normalizer {

    /** Inclui o espaço não separável, que aparece em texto colado de planilha e de página web. */
    private static final Pattern SPACES = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern GTIN = Pattern.compile("[0-9]{8}|[0-9]{12,14}");
    private static final Map<String, String> UNIT_SYNONYMS = Map.of(
            "UND", "UN", "UNI", "UN", "UNID", "UN", "UNIDADE", "UN");

    private Normalizer() {
    }

    public static String text(String raw) {
        if (raw == null) {
            return null;
        }
        String text = SPACES.matcher(raw).replaceAll(" ").strip();
        return text.isEmpty() ? null : text;
    }

    public static String unit(String raw) {
        String unit = text(raw);
        if (unit == null) {
            return null;
        }
        unit = unit.replace(" ", "").toUpperCase(Locale.ROOT);
        return UNIT_SYNONYMS.getOrDefault(unit, unit);
    }

    /** Zeros à esquerda fazem parte do número do pedido e ficam. */
    public static String orderNumber(String raw) {
        String number = text(raw);
        return number == null ? null : number.toUpperCase(Locale.ROOT);
    }

    /**
     * Código de barras do produto, ou {@code null} se não serve para reconhecer um item: "SEM GTIN",
     * dígito verificador errado ou só zeros, que casariam produtos diferentes.
     */
    public static String gtin(String raw) {
        String gtin = text(raw);
        if (gtin == null || !GTIN.matcher(gtin).matches() || gtin.chars().allMatch(c -> c == '0')) {
            return null;
        }
        int sum = 0;
        int weight = 3;
        for (int i = gtin.length() - 2; i >= 0; i--) {
            sum += (gtin.charAt(i) - '0') * weight;
            weight = 4 - weight;
        }
        return (10 - sum % 10) % 10 == gtin.charAt(gtin.length() - 1) - '0' ? gtin : null;
    }
}
