package com.documentflow.reconciliation.domain;

import com.documentflow.reconciliation.rules.FindingCandidate;
import com.documentflow.reconciliation.rules.RuleCode;
import com.documentflow.reconciliation.rules.Severity;
import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Uma divergência. A conferência a cria, atualiza e encerra; o usuário a reconhece ou descarta. A
 * identidade é o fingerprint: reconferir nunca cria outra para o mesmo problema (RF-035).
 */
@Entity
@Table(name = "finding")
public class Finding extends TenantEntity {

    @Column(name = "company_id")
    private UUID companyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "rule_code", nullable = false, length = 40, updatable = false)
    private RuleCode ruleCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Severity severity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private FindingStatus status;

    @Column(nullable = false, length = 64, updatable = false)
    private String fingerprint;

    @Column(name = "values_hash", nullable = false, length = 64)
    private String valuesHash;

    @Column(name = "invoice_id")
    private UUID invoiceId;

    @Column(name = "purchase_order_id")
    private UUID purchaseOrderId;

    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "document_id")
    private UUID documentId;

    @Column(name = "expected_value", nullable = false, length = 200)
    private String expectedValue;

    @Column(name = "actual_value", nullable = false, length = 200)
    private String actualValue;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, String> details;

    @Column(name = "first_run_id", nullable = false, updatable = false)
    private UUID firstRunId;

    @Column(name = "last_run_id", nullable = false)
    private UUID lastRunId;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Version
    private long version;

    protected Finding() {
    }

    public Finding(UUID organizationId, FindingCandidate found, UUID runId) {
        super(organizationId);
        this.ruleCode = found.rule();
        this.fingerprint = found.fingerprint();
        this.firstRunId = runId;
        this.status = FindingStatus.OPEN;
        copy(found, runId);
    }

    /**
     * A conferência achou o mesmo problema de novo.
     *
     * @return o que mudou para o usuário, ou vazio se ele continua como estava
     */
    public Optional<FindingAction> reproduce(FindingCandidate found, UUID runId) {
        boolean sameValues = valuesHash.equals(found.valuesHash());
        if (sameValues && status != FindingStatus.RESOLVED) {
            // gravidade e referências acompanham sem reabrir nada
            if (severity != found.severity() || !Objects.equals(companyId, found.companyId())
                    || !Objects.equals(invoiceId, found.invoiceId())
                    || !Objects.equals(purchaseOrderId, found.purchaseOrderId())
                    || !Objects.equals(paymentId, found.paymentId())
                    || !Objects.equals(documentId, found.documentId())) {
                copy(found, runId);
            }
            return Optional.empty();
        }
        FindingAction action = status == FindingStatus.OPEN ? FindingAction.UPDATED : FindingAction.REOPENED;
        status = FindingStatus.OPEN;
        resolvedAt = null;
        copy(found, runId);
        return Optional.of(action);
    }

    /** A conferência não achou mais o problema. O que o usuário descartou fica descartado. */
    public Optional<FindingAction> disappear(UUID runId, Instant now) {
        if (status != FindingStatus.OPEN && status != FindingStatus.ACKNOWLEDGED) {
            return Optional.empty();
        }
        status = FindingStatus.RESOLVED;
        resolvedAt = now;
        lastRunId = runId;
        return Optional.of(FindingAction.RESOLVED);
    }

    /** @return falso se a situação atual não permite */
    public boolean acknowledge() {
        if (status != FindingStatus.OPEN && status != FindingStatus.DISMISSED) {
            return false;
        }
        status = FindingStatus.ACKNOWLEDGED;
        return true;
    }

    /** @return falso se a situação atual não permite */
    public boolean dismiss() {
        if (status != FindingStatus.OPEN && status != FindingStatus.ACKNOWLEDGED) {
            return false;
        }
        status = FindingStatus.DISMISSED;
        return true;
    }

    private void copy(FindingCandidate found, UUID runId) {
        this.companyId = found.companyId();
        this.severity = found.severity();
        this.valuesHash = found.valuesHash();
        this.invoiceId = found.invoiceId();
        this.purchaseOrderId = found.purchaseOrderId();
        this.paymentId = found.paymentId();
        this.documentId = found.documentId();
        this.expectedValue = found.expected();
        this.actualValue = found.actual();
        this.details = new LinkedHashMap<>(found.details());
        this.lastRunId = runId;
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public RuleCode getRuleCode() {
        return ruleCode;
    }

    public Severity getSeverity() {
        return severity;
    }

    public FindingStatus getStatus() {
        return status;
    }

    public String getFingerprint() {
        return fingerprint;
    }

    public UUID getInvoiceId() {
        return invoiceId;
    }

    public UUID getPurchaseOrderId() {
        return purchaseOrderId;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public UUID getDocumentId() {
        return documentId;
    }

    public String getExpectedValue() {
        return expectedValue;
    }

    public String getActualValue() {
        return actualValue;
    }

    public Map<String, String> getDetails() {
        return details;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public long getVersion() {
        return version;
    }
}
