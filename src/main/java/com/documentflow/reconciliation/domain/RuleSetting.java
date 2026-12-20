package com.documentflow.reconciliation.domain;

import com.documentflow.reconciliation.rules.Parameter;
import com.documentflow.reconciliation.rules.RuleCode;
import com.documentflow.reconciliation.rules.RuleSettings;
import com.documentflow.reconciliation.rules.Severity;
import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** O que uma organização mudou numa regra. */
@Entity
@Table(name = "rule_setting")
public class RuleSetting extends TenantEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "rule_code", nullable = false, length = 40, updatable = false)
    private RuleCode ruleCode;

    @Column(nullable = false)
    private boolean enabled;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Severity severity;

    /** Os valores como texto, para o número voltar exatamente como entrou. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, String> parameters;

    @Version
    private long version;

    protected RuleSetting() {
    }

    public RuleSetting(UUID organizationId, RuleCode ruleCode) {
        super(organizationId);
        this.ruleCode = ruleCode;
    }

    public void change(RuleSettings settings) {
        this.enabled = settings.enabled();
        this.severity = settings.severity();
        Map<String, String> values = new LinkedHashMap<>();
        settings.parameters().forEach((name, value) -> values.put(name.key(), value.toPlainString()));
        this.parameters = values;
    }

    public RuleSettings settings() {
        Map<Parameter, BigDecimal> values = new EnumMap<>(Parameter.class);
        ruleCode.parameters().stream()
                .filter(p -> parameters.containsKey(p.key()))
                .forEach(p -> values.put(p, new BigDecimal(parameters.get(p.key()))));
        return new RuleSettings(enabled, severity, values);
    }

    public RuleCode getRuleCode() {
        return ruleCode;
    }
}
