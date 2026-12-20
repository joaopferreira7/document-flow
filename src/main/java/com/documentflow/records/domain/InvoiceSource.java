package com.documentflow.records.domain;

import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

/** Um documento que traz a nota. O primeiro é a origem dos dados; os demais são reenvios da mesma chave. */
@Entity
@Table(name = "invoice_source")
public class InvoiceSource extends TenantEntity {

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "document_id", nullable = false, updatable = false)
    private UUID documentId;

    @Column(name = "content_differs", nullable = false)
    private boolean contentDiffers;

    /** Total da nota neste arquivo, que pode não ser o da nota gravada. */
    @Column(name = "total_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal totalAmount;

    protected InvoiceSource() {
    }

    public InvoiceSource(UUID organizationId, UUID invoiceId, UUID documentId) {
        super(organizationId);
        this.invoiceId = invoiceId;
        this.documentId = documentId;
    }

    public void update(boolean contentDiffers, BigDecimal totalAmount) {
        this.contentDiffers = contentDiffers;
        this.totalAmount = totalAmount;
    }

    public UUID getInvoiceId() {
        return invoiceId;
    }

    public UUID getDocumentId() {
        return documentId;
    }

    public boolean isContentDiffers() {
        return contentDiffers;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }
}
