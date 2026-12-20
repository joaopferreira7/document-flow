package com.documentflow.reconciliation.domain;

import com.documentflow.reconciliation.matching.MatchMethod;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;

/** A nota e o pedido repetem os itens para as consultas não precisarem passar por outro módulo. */
@Entity
@Table(name = "invoice_item_link")
public class InvoiceItemLink extends Link {

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "invoice_item_id", nullable = false, updatable = false)
    private UUID invoiceItemId;

    @Column(name = "purchase_order_id", nullable = false, updatable = false)
    private UUID purchaseOrderId;

    @Column(name = "purchase_order_item_id", nullable = false, updatable = false)
    private UUID purchaseOrderItemId;

    protected InvoiceItemLink() {
    }

    public InvoiceItemLink(UUID organizationId, UUID invoiceId, UUID invoiceItemId, UUID purchaseOrderId,
            UUID purchaseOrderItemId, MatchMethod method) {
        super(organizationId, method);
        this.invoiceId = invoiceId;
        this.invoiceItemId = invoiceItemId;
        this.purchaseOrderId = purchaseOrderId;
        this.purchaseOrderItemId = purchaseOrderItemId;
    }

    public UUID getInvoiceId() {
        return invoiceId;
    }

    public UUID getInvoiceItemId() {
        return invoiceItemId;
    }

    public UUID getPurchaseOrderId() {
        return purchaseOrderId;
    }

    public UUID getPurchaseOrderItemId() {
        return purchaseOrderItemId;
    }
}
