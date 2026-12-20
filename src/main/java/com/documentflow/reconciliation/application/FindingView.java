package com.documentflow.reconciliation.application;

import com.documentflow.reconciliation.domain.Finding;
import com.documentflow.reconciliation.domain.FindingStatus;
import com.documentflow.reconciliation.rules.RuleCode;
import com.documentflow.reconciliation.rules.Severity;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** {@code version} volta nos pedidos de reconhecer e descartar. */
public record FindingView(UUID id, RuleCode ruleCode, Severity severity, FindingStatus status, UUID companyId,
        UUID invoiceId, UUID purchaseOrderId, UUID paymentId, UUID documentId, String expectedValue,
        String actualValue, Map<String, String> details, long version, Instant createdAt, Instant updatedAt,
        Instant resolvedAt) {

    static FindingView of(Finding f) {
        return new FindingView(f.getId(), f.getRuleCode(), f.getSeverity(), f.getStatus(), f.getCompanyId(),
                f.getInvoiceId(), f.getPurchaseOrderId(), f.getPaymentId(), f.getDocumentId(), f.getExpectedValue(),
                f.getActualValue(), f.getDetails(), f.getVersion(), f.getCreatedAt(), f.getUpdatedAt(),
                f.getResolvedAt());
    }
}
