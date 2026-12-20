package com.documentflow.reconciliation.domain;

import com.documentflow.reconciliation.matching.MatchMethod;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "invoice_order_link")
public class InvoiceOrderLink extends Link {

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "purchase_order_id", nullable = false, updatable = false)
    private UUID purchaseOrderId;

    protected InvoiceOrderLink() {
    }

    public InvoiceOrderLink(UUID organizationId, UUID invoiceId, UUID purchaseOrderId, MatchMethod method) {
        super(organizationId, method);
        this.invoiceId = invoiceId;
        this.purchaseOrderId = purchaseOrderId;
    }

    public UUID getInvoiceId() {
        return invoiceId;
    }

    public UUID getPurchaseOrderId() {
        return purchaseOrderId;
    }
}
