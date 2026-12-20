package com.documentflow.reconciliation.rules;

import org.springframework.modulith.NamedInterface;

import static com.documentflow.reconciliation.rules.Parameter.AMOUNT;
import static com.documentflow.reconciliation.rules.Parameter.GRACE_DAYS;
import static com.documentflow.reconciliation.rules.Parameter.PERCENT;
import static com.documentflow.reconciliation.rules.Severity.CRITICAL;
import static com.documentflow.reconciliation.rules.Severity.HIGH;
import static com.documentflow.reconciliation.rules.Severity.LOW;
import static com.documentflow.reconciliation.rules.Severity.MEDIUM;

import java.util.List;

/**
 * O catálogo de regras (docs/REQUIREMENTS.md, seção 1.4), com a gravidade padrão e o que cada regra
 * aceita configurar.
 */
@NamedInterface("model")
public enum RuleCode {
    SUPPLIER_TAX_ID_MISMATCH(CRITICAL),
    COMPANY_MISMATCH(HIGH),
    INVOICE_DUPLICATE_SUBMISSION(CRITICAL),
    INVOICE_NUMBER_REUSED(HIGH),
    PAYMENT_DUPLICATE(CRITICAL),
    UNIT_PRICE_MISMATCH(HIGH, PERCENT, AMOUNT),
    ORDER_TOTAL_EXCEEDED(HIGH, PERCENT, AMOUNT),
    PAYMENT_AMOUNT_MISMATCH(CRITICAL, AMOUNT, GRACE_DAYS),
    QUANTITY_EXCEEDED(HIGH, PERCENT),
    ITEM_NOT_IN_ORDER(MEDIUM),
    UNIT_MISMATCH(MEDIUM),
    ORDER_REFERENCE_NOT_FOUND(HIGH),
    INVOICE_WITHOUT_ORDER(MEDIUM),
    ORDER_NOT_INVOICED(LOW, GRACE_DAYS),
    INSTALLMENT_UNPAID(MEDIUM, GRACE_DAYS),
    PAYMENT_WITHOUT_INVOICE(HIGH),
    CANCELLED_INVOICE_PAID(CRITICAL),
    DANFE_WITHOUT_XML(LOW, GRACE_DAYS);

    private final Severity defaultSeverity;
    private final List<Parameter> parameters;

    RuleCode(Severity defaultSeverity, Parameter... parameters) {
        this.defaultSeverity = defaultSeverity;
        this.parameters = List.of(parameters);
    }

    public Severity defaultSeverity() {
        return defaultSeverity;
    }

    public List<Parameter> parameters() {
        return parameters;
    }
}
