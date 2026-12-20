package com.documentflow.reconciliation.application;

import com.documentflow.audit.AuditLog;
import com.documentflow.reconciliation.domain.RuleSetting;
import com.documentflow.reconciliation.persistence.RuleSettingRepository;
import com.documentflow.reconciliation.rules.Parameter;
import com.documentflow.reconciliation.rules.RuleCode;
import com.documentflow.reconciliation.rules.RuleSettings;
import com.documentflow.reconciliation.rules.Severity;
import com.documentflow.shared.error.ApiException;
import com.documentflow.shared.tenant.TenantContext;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Regra ativa, gravidade e tolerâncias por organização (RF-034). */
@Service
public class RuleSettingService {

    private final RuleSettingRepository settings;
    private final AuditLog audit;

    private final Linker linker;

    RuleSettingService(Linker linker, RuleSettingRepository settings, AuditLog audit) {
        this.linker = linker;
        this.settings = settings;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<RuleView> list() {
        return effective().entrySet().stream().map(e -> RuleView.of(e.getKey(), e.getValue())).toList();
    }

    /** O que vale para cada regra: o que a organização gravou ou o padrão do catálogo. */
    @Transactional(readOnly = true)
    public Map<RuleCode, RuleSettings> effective() {
        Map<RuleCode, RuleSettings> all = new EnumMap<>(RuleCode.class);
        Arrays.stream(RuleCode.values()).forEach(code -> all.put(code, RuleSettings.defaultOf(code)));
        settings.findAll().forEach(s -> all.put(s.getRuleCode(), s.settings()));
        return all;
    }

    /**
     * Grava a configuração inteira da regra: o que não for informado volta ao padrão. Vale da próxima
     * conferência em diante.
     */
    @Transactional
    public RuleView save(RuleCode code, boolean enabled, Severity severity, Map<String, BigDecimal> parameters) {
        Map<String, Parameter> accepted = code.parameters().stream()
                .collect(Collectors.toMap(Parameter::key, Function.identity()));
        Map<Parameter, BigDecimal> values = new EnumMap<>(Parameter.class);
        if (parameters != null) {
            parameters.forEach((name, value) -> {
                Parameter parameter = accepted.get(name);
                if (parameter == null) {
                    throw invalid("A regra " + code + " não aceita o ajuste " + name + ".");
                }
                if (!parameter.accepts(value)) {
                    throw invalid("Valor inválido para " + name + ".");
                }
                values.put(parameter, value);
            });
        }
        // duas gravações da mesma regra ao mesmo tempo tentariam criar a mesma linha
        linker.lock();
        RuleSetting setting = settings.findByRuleCode(code)
                .orElseGet(() -> new RuleSetting(TenantContext.current(), code));
        setting.change(new RuleSettings(enabled, severity != null ? severity : code.defaultSeverity(), values));
        setting = settings.saveAndFlush(setting);
        audit.record("RULE_SETTING_SAVED", "rule_setting", setting.getId(), Map.of("ruleCode", code.name()));
        return RuleView.of(code, setting.settings());
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }
}
