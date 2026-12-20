package com.documentflow.ingestion.parser.csv;

import com.documentflow.ingestion.parser.Normalizer;
import com.documentflow.shared.taxid.AccessKey;
import com.documentflow.shared.taxid.Cnpj;
import com.documentflow.shared.taxid.Cpf;
import com.documentflow.shared.taxid.TaxId;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.function.Function;

/**
 * Do texto de uma célula para o valor, com os limites das colunas do banco: o que passa daqui não pode
 * falhar ao gravar. Fora deles, {@link IllegalArgumentException}.
 */
final class CsvValues {

    static final String CNPJ_EXPECTED =
            "informe um CNPJ válido (se começa com zero, formate a coluna como texto no Excel)";
    static final String TAX_ID_EXPECTED =
            "informe um CNPJ ou CPF válido (se começa com zero, formate a coluna como texto no Excel)";
    static final String DATE_EXPECTED = "use dd/mm/aaaa ou aaaa-mm-dd";

    private static final DateTimeFormatter BRAZILIAN =
            DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT);

    private CsvValues() {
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

    /** A nota de produtor rural é emitida por CPF, e o pedido e o pagamento dela também. */
    static TaxId taxId(String text) {
        String digits = Cnpj.normalize(text);
        return digits.length() == 11 ? new Cpf(digits) : new Cnpj(digits);
    }

    static LocalDate date(String text) {
        try {
            LocalDate date = text.indexOf('/') >= 0 ? LocalDate.parse(text, BRAZILIAN) : LocalDate.parse(text);
            require(date.getYear() / 100 == 20);
            return date;
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(e);
        }
    }

    /** Vírgula decimal e sem separador de milhar. Casas a mais são recusadas, nunca arredondadas. */
    static Function<String, BigDecimal> decimal(int integerDigits, int scale) {
        return text -> {
            require(text.matches("[0-9]{1," + integerDigits + "}(,[0-9]{1," + scale + "})?"));
            return new BigDecimal(text.replace(',', '.'));
        };
    }

    static Function<String, BigDecimal> positiveDecimal(int integerDigits, int scale) {
        return decimal(integerDigits, scale).andThen(value -> {
            require(value.signum() > 0);
            return value;
        });
    }

    static Function<String, Integer> integer(int max) {
        return text -> {
            require(text.matches("[0-9]{1,9}"));
            int value = Integer.parseInt(text);
            require(value >= 1 && value <= max);
            return value;
        };
    }

    static AccessKey accessKey(String text) {
        return AccessKey.parse(text);
    }

    /** Conferido depois de normalizar: passar para maiúsculas pode aumentar o texto. */
    private static String atMost(int maxLength, String text) {
        require(text.codePointCount(0, text.length()) <= maxLength);
        return text;
    }

    private static void require(boolean condition) {
        if (!condition) {
            throw new IllegalArgumentException("Valor fora do modelo CSV");
        }
    }
}
