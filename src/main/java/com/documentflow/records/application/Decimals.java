package com.documentflow.records.application;

import java.math.BigDecimal;

final class Decimals {

    private Decimals() {
    }

    /** Sem os zeros que só a coluna do banco acrescentou: 10,5 em vez de 10,5000000000, e 100 em vez de 1E+2. */
    static BigDecimal plain(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }
}
