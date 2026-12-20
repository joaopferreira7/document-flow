package com.documentflow.reconciliation.web;

import com.documentflow.reconciliation.application.RuleSettingService;
import com.documentflow.reconciliation.application.RuleView;
import com.documentflow.reconciliation.rules.RuleCode;
import com.documentflow.reconciliation.rules.Severity;
import com.documentflow.shared.security.Authz;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** O catálogo de regras como vale para a organização. São poucas: a lista não é paginada. */
@RestController
@RequestMapping("/api/v1/rules")
class RuleController {

    /** Sem {@code severity} ou sem um ajuste, vale o padrão do catálogo. */
    record RuleRequest(@NotNull Boolean enabled, Severity severity, Map<String, BigDecimal> parameters) {
    }

    private final RuleSettingService rules;

    RuleController(RuleSettingService rules) {
        this.rules = rules;
    }

    @GetMapping
    @PreAuthorize(Authz.ANY_MEMBER)
    List<RuleView> list() {
        return rules.list();
    }

    @PutMapping("/{code}")
    @PreAuthorize(Authz.MANAGER)
    RuleView save(@PathVariable RuleCode code, @Valid @RequestBody RuleRequest request) {
        return rules.save(code, request.enabled(), request.severity(), request.parameters());
    }
}
