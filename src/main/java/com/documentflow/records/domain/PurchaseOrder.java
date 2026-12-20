package com.documentflow.records.domain;

import com.documentflow.records.PurchaseOrderContent;
import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Pedido de compra. Vale o conteúdo do arquivo enviado por último; os itens são atualizados à parte. */
@Entity
@Table(name = "purchase_order")
public class PurchaseOrder extends TenantEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "business_partner_id", nullable = false)
    private UUID supplierId;

    @Column(name = "source_document_id", nullable = false)
    private UUID sourceDocumentId;

    @Column(name = "source_uploaded_at", nullable = false)
    private Instant sourceUploadedAt;

    @Column(name = "order_number", nullable = false, length = 60, updatable = false)
    private String orderNumber;

    @Column(name = "issue_date", nullable = false)
    private LocalDate issueDate;

    @Column(name = "expected_delivery_date")
    private LocalDate expectedDeliveryDate;

    @Column(name = "total_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal totalAmount;

    protected PurchaseOrder() {
    }

    public PurchaseOrder(UUID organizationId, UUID companyId, String orderNumber) {
        super(organizationId);
        this.companyId = companyId;
        this.orderNumber = orderNumber;
    }

    public void update(UUID supplierId, UUID sourceDocumentId, Instant sourceUploadedAt,
            PurchaseOrderContent content) {
        this.supplierId = supplierId;
        this.sourceDocumentId = sourceDocumentId;
        this.sourceUploadedAt = sourceUploadedAt;
        this.issueDate = content.issueDate();
        this.expectedDeliveryDate = content.expectedDeliveryDate();
        this.totalAmount = content.totalAmount();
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

    public String getOrderNumber() {
        return orderNumber;
    }

    public LocalDate getIssueDate() {
        return issueDate;
    }

    public LocalDate getExpectedDeliveryDate() {
        return expectedDeliveryDate;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }
}
