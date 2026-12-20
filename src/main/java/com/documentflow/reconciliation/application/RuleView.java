package com.documentflow.reconciliation.application;

import com.documentflow.reconciliation.rules.Parameter;
import com.documentflow.reconciliation.rules.RuleCode;
import com.documentflow.reconciliation.rules.RuleSettings;
import com.documentflow.reconciliation.rules.Severity;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Uma regra como vale hoje para a organização. {@code parameters} traz tudo o que a regra aceita
 * ajustar, com o valor atual.
 */
public record RuleView(RuleCode code, boolean enabled, Severity severity, Severity defaultSeverity,
        Map<String, BigDecimal> parameters) {

    static RuleView of(RuleCode code, RuleSettings settings) {
        Map<String, BigDecimal> parameters = new LinkedHashMap<>();
        for (Parameter parameter : code.parameters()) {
            parameters.put(parameter.key(), settings.get(parameter));
        }
        return new RuleView(code, settings.enabled(), settings.severity(), code.defaultSeverity(), parameters);
    }
}
