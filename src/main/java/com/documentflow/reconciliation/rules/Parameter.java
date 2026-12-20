package com.documentflow.reconciliation.rules;

import java.math.BigDecimal;

/** Um ajuste de regra. O padrão de todos é zero: nenhuma folga. */
public enum Parameter {
    /** Folga em percentual do valor esperado. */
    PERCENT("percent", new BigDecimal("100"), 2),
    /** Folga em reais. */
    AMOUNT("amount", new BigDecimal("1000000000"), 2),
    /** Dias de tolerância depois de um prazo. */
    GRACE_DAYS("graceDays", new BigDecimal("3650"), 0);

    private final String key;
    private final BigDecimal max;
    private final int decimals;

    Parameter(String key, BigDecimal max, int decimals) {
        this.key = key;
        this.max = max;
        this.decimals = decimals;
    }

    /** Nome na API e no banco. */
    public String key() {
        return key;
    }

    public boolean accepts(BigDecimal value) {
        return value != null && value.signum() >= 0 && value.compareTo(max) <= 0
                && value.stripTrailingZeros().scale() <= decimals;
    }
}
