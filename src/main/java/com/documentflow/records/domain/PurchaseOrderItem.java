package com.documentflow.records.domain;

import com.documentflow.records.PurchaseOrderContent;
import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

/** Item do pedido. O id sobrevive à reimportação, porque vínculos com itens de nota apontam para ele. */
@Entity
@Table(name = "purchase_order_item")
public class PurchaseOrderItem extends TenantEntity {

    @Column(name = "purchase_order_id", nullable = false, updatable = false)
    private UUID purchaseOrderId;

    @Column(name = "line_number", nullable = false, updatable = false)
    private int lineNumber;

    @Column(name = "item_code", nullable = false, length = 60)
    private String itemCode;

    @Column(length = 14)
    private String gtin;

    @Column(nullable = false, length = 200)
    private String description;

    @Column(nullable = false, length = 6)
    private String unit;

    @Column(nullable = false, precision = 15, scale = 4)
    private BigDecimal quantity;

    @Column(name = "unit_price", nullable = false, precision = 21, scale = 10)
    private BigDecimal unitPrice;

    @Column(name = "total_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal totalAmount;

    protected PurchaseOrderItem() {
    }

    public PurchaseOrderItem(UUID organizationId, UUID purchaseOrderId, PurchaseOrderContent.Item content) {
        super(organizationId);
        this.purchaseOrderId = purchaseOrderId;
        this.lineNumber = content.lineNumber();
        update(content);
    }

    public void update(PurchaseOrderContent.Item content) {
        this.itemCode = content.itemCode();
        this.gtin = content.gtin();
        this.description = content.description();
        this.unit = content.unit();
        this.quantity = content.quantity();
        this.unitPrice = content.unitPrice();
        this.totalAmount = content.totalAmount();
    }

    public PurchaseOrderContent.Item content() {
        return new PurchaseOrderContent.Item(lineNumber, itemCode, gtin, description, unit, quantity, unitPrice);
    }

    public UUID getPurchaseOrderId() {
        return purchaseOrderId;
    }

    public int getLineNumber() {
        return lineNumber;
    }

    public String getItemCode() {
        return itemCode;
    }

    public String getGtin() {
        return gtin;
    }
}
