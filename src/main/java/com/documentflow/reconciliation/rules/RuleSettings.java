package com.documentflow.reconciliation.rules;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Como uma organização quer uma regra. A gravidade é a do caso principal: o caso mais leve de uma regra
 * (outra filial, reenvio igual, pago a menos) mantém a gravidade do catálogo.
 */
public record RuleSettings(boolean enabled, Severity severity, Map<Parameter, BigDecimal> parameters) {

    public static RuleSettings defaultOf(RuleCode code) {
        return new RuleSettings(true, code.defaultSeverity(), Map.of());
    }

    public BigDecimal get(Parameter parameter) {
        return parameters.getOrDefault(parameter, BigDecimal.ZERO);
    }

    /** Dentro da folga em reais ou da folga percentual: basta uma. */
    public boolean tolerates(BigDecimal difference, BigDecimal expected) {
        BigDecimal size = difference.abs();
        return size.compareTo(get(Parameter.AMOUNT)) <= 0
                || size.multiply(new BigDecimal("100"))
                        .compareTo(expected.abs().multiply(get(Parameter.PERCENT))) <= 0;
    }
}
