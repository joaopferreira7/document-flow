package com.documentflow.ingestion.parser.nfe;

import com.documentflow.ingestion.parser.Normalizer;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoField;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAccessor;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Do texto de um campo para o valor dele. Os limites são os do leiaute da NF-e, que cabem nas colunas
 * do banco: o que passa daqui não pode falhar ao gravar. Fora deles, {@link IllegalArgumentException}.
 */
final class Values {

    /** Número com que a SEFAZ registra uma autorização ou um evento. */
    static final Function<String, String> PROTOCOL = matching("[0-9]{15}|[0-9]{17}");

    private Values() {
    }

    static Function<String, String> text(int maxLength) {
        return text -> atMost(maxLength, text);
    }

    static Function<String, String> orderNumber(int maxLength) {
        return text -> atMost(maxLength, Normalizer.orderNumber(text));
    }

    static String unit(String text) {
        return atMost(6, Normalizer.unit(text));
    }

    static Function<String, String> matching(String regex) {
        Pattern pattern = Pattern.compile(regex);
        return text -> {
            require(pattern.matcher(text).matches());
            return text;
        };
    }

    static Function<String, Integer> integer(int min, int max) {
        return text -> {
            require(text.matches("[0-9]{1,9}"));
            int value = Integer.parseInt(text);
            require(value >= min && value <= max);
            return value;
        };
    }

    static BigDecimal money(String text) {
        return decimal(text, 13, 2);
    }

    static BigDecimal quantity(String text) {
        return decimal(text, 11, 4);
    }

    static BigDecimal unitPrice(String text) {
        return decimal(text, 11, 10);
    }

    /** Sem fração de segundo: o leiaute não tem, e o banco a arredondaria. */
    static OffsetDateTime dateTime(String text) {
        try {
            return inThisCentury(OffsetDateTime.parse(text)).truncatedTo(ChronoUnit.SECONDS);
        } catch (DateTimeException e) {
            throw new IllegalArgumentException(e);
        }
    }

    static LocalDate date(String text) {
        try {
            return inThisCentury(LocalDate.parse(text));
        } catch (DateTimeException e) {
            throw new IllegalArgumentException(e);
        }
    }

    /** Sempre positivo: valor negativo não existe na NF-e. */
    private static BigDecimal decimal(String text, int integerDigits, int scale) {
        require(text.matches("[0-9]{1," + integerDigits + "}(\\.[0-9]{1," + scale + "})?"));
        return new BigDecimal(text);
    }

    private static <T extends TemporalAccessor> T inThisCentury(T date) {
        require(date.get(ChronoField.YEAR) / 100 == 20);
        return date;
    }

    /** Conferido depois de normalizar: passar para maiúsculas pode aumentar o texto. */
    private static String atMost(int maxLength, String text) {
        require(text.codePointCount(0, text.length()) <= maxLength);
        return text;
    }

    private static void require(boolean condition) {
        if (!condition) {
            throw new IllegalArgumentException("Valor fora do leiaute da NF-e");
        }
    }
}
