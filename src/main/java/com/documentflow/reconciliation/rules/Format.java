package com.documentflow.reconciliation.rules;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Como os valores aparecem numa divergência. O mesmo valor dá sempre o mesmo texto, qualquer que seja a
 * escala com que veio: é dele que sai o hash que decide se a divergência mudou.
 */
final class Format {

    private Format() {
    }

    static String money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    /** Preço unitário: pelo menos duas casas, e mais se existirem. */
    static String price(BigDecimal value) {
        BigDecimal exact = value.stripTrailingZeros();
        return (exact.scale() < 2 ? exact.setScale(2) : exact).toPlainString();
    }

    static String quantity(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
