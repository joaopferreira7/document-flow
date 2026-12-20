package com.documentflow.records.domain;

import com.documentflow.records.PaymentContent;
import com.documentflow.shared.persistence.TenantEntity;
import com.documentflow.shared.taxid.AccessKey;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Pagamento, identificado pela empresa e pela referência externa. Vale o arquivo enviado por último. */
@Entity
@Table(name = "payment")
public class Payment extends TenantEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "business_partner_id", nullable = false)
    private UUID supplierId;

    @Column(name = "source_document_id", nullable = false)
    private UUID sourceDocumentId;

    @Column(name = "source_uploaded_at", nullable = false)
    private Instant sourceUploadedAt;

    @Column(name = "external_reference", nullable = false, length = 60, updatable = false)
    private String externalReference;

    @Column(name = "payment_date", nullable = false)
    private LocalDate paymentDate;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @Column(name = "invoice_access_key", length = 44)
    private String invoiceAccessKey;

    @Column(name = "invoice_number")
    private Integer invoiceNumber;

    protected Payment() {
    }

    public Payment(UUID organizationId, UUID companyId, String externalReference) {
        super(organizationId);
        this.companyId = companyId;
        this.externalReference = externalReference;
    }

    public void update(UUID supplierId, UUID sourceDocumentId, Instant sourceUploadedAt, PaymentContent content) {
        this.supplierId = supplierId;
        this.sourceDocumentId = sourceDocumentId;
        this.sourceUploadedAt = sourceUploadedAt;
        this.paymentDate = content.paymentDate();
        this.amount = content.amount();
        this.invoiceAccessKey = content.invoiceAccessKey() == null ? null : content.invoiceAccessKey().value();
        this.invoiceNumber = content.invoiceNumber();
    }

    public PaymentContent content() {
        return new PaymentContent(externalReference, paymentDate, amount,
                invoiceAccessKey == null ? null : new AccessKey(invoiceAccessKey), invoiceNumber);
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public UUID getSourceDocumentId() {
        return sourceDocumentId;
    }

    public Instant getSourceUploadedAt() {
        return sourceUploadedAt;
    }

    public String getExternalReference() {
        return externalReference;
    }

    public LocalDate getPaymentDate() {
        return paymentDate;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getInvoiceAccessKey() {
        return invoiceAccessKey;
    }

    public Integer getInvoiceNumber() {
        return invoiceNumber;
    }
}
