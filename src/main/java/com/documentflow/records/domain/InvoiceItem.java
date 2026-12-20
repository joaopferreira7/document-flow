package com.documentflow.records.domain;

import com.documentflow.records.InvoiceContent;
import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

/** Item da nota. O id sobrevive ao reprocessamento, porque vínculos com o pedido apontam para ele. */
@Entity
@Table(name = "invoice_item")
public class InvoiceItem extends TenantEntity {

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(name = "line_number", nullable = false, updatable = false)
    private int lineNumber;

    @Column(name = "supplier_code", nullable = false, length = 60)
    private String supplierCode;

    @Column(length = 14)
    private String gtin;

    @Column(nullable = false, length = 120)
    private String description;

    @Column(nullable = false, length = 8)
    private String ncm;

    @Column(nullable = false, length = 4)
    private String cfop;

    @Column(nullable = false, length = 6)
    private String unit;

    @Column(nullable = false, precision = 15, scale = 4)
    private BigDecimal quantity;

    @Column(name = "unit_price", nullable = false, precision = 21, scale = 10)
    private BigDecimal unitPrice;

    @Column(name = "total_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "in_products_total", nullable = false)
    private boolean inProductsTotal;

    @Column(name = "order_reference", length = 15)
    private String orderReference;

    @Column(name = "order_line_reference")
    private Integer orderLineReference;

    /** Nulo numa nota lida antes de o desconto ser extraído. */
    @Column(name = "discount_amount", precision = 15, scale = 2)
    private BigDecimal discountAmount;

    protected InvoiceItem() {
    }

    public InvoiceItem(UUID organizationId, UUID invoiceId, InvoiceContent.Item content) {
        super(organizationId);
        this.invoiceId = invoiceId;
        this.lineNumber = content.lineNumber();
        update(content);
    }

    public void update(InvoiceContent.Item content) {
        this.supplierCode = content.supplierCode();
        this.gtin = content.gtin();
        this.description = content.description();
        this.ncm = content.ncm();
        this.cfop = content.cfop();
        this.unit = content.unit();
        this.quantity = content.quantity();
        this.unitPrice = content.unitPrice();
        this.totalAmount = content.totalAmount();
        this.inProductsTotal = content.inProductsTotal();
        this.orderReference = content.orderReference();
        this.orderLineReference = content.orderLineReference();
        this.discountAmount = content.discountAmount();
    }

    public InvoiceContent.Item content() {
        return new InvoiceContent.Item(lineNumber, supplierCode, gtin, description, ncm, cfop, unit, quantity,
                unitPrice, totalAmount, inProductsTotal, orderReference, orderLineReference, discountAmount);
    }

    public UUID getInvoiceId() {
        return invoiceId;
    }

    public int getLineNumber() {
        return lineNumber;
    }
}
