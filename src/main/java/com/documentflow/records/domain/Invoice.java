package com.documentflow.records.domain;

import com.documentflow.records.InvoiceContent;
import com.documentflow.shared.persistence.TenantEntity;
import com.documentflow.shared.taxid.AccessKey;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Nota fiscal de compra. Os dados vêm de um documento só, o de origem: outro arquivo com a mesma
 * chave não os altera (ver {@link InvoiceSource}).
 */
@Entity
@Table(name = "invoice")
public class Invoice extends TenantEntity {

    @Column(name = "company_id", nullable = false)
    private UUID companyId;

    @Column(name = "business_partner_id", nullable = false)
    private UUID supplierId;

    @Column(name = "source_document_id", nullable = false, updatable = false)
    private UUID sourceDocumentId;

    @Column(name = "access_key", nullable = false, length = 44, updatable = false)
    private String accessKey;

    @Column(nullable = false)
    private int series;

    @Column(nullable = false)
    private int number;

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt;

    @Column(name = "products_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal productsAmount;

    @Column(name = "total_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "order_reference", length = 60)
    private String orderReference;

    @Column(name = "authorization_protocol", nullable = false, length = 17)
    private String authorizationProtocol;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private InvoiceStatus status;

    protected Invoice() {
    }

    public Invoice(UUID organizationId, UUID sourceDocumentId, UUID companyId, UUID supplierId,
            InvoiceContent content) {
        super(organizationId);
        this.sourceDocumentId = sourceDocumentId;
        this.accessKey = content.accessKey().value();
        this.status = InvoiceStatus.ACTIVE;
        update(companyId, supplierId, content);
    }

    /** Nova leitura do documento de origem. Itens e parcelas são atualizados à parte. */
    public void update(UUID companyId, UUID supplierId, InvoiceContent content) {
        this.companyId = companyId;
        this.supplierId = supplierId;
        this.series = content.series();
        this.number = content.number();
        this.issuedAt = content.issuedAt();
        this.productsAmount = content.productsAmount();
        this.totalAmount = content.totalAmount();
        this.orderReference = content.orderReference();
        this.authorizationProtocol = content.authorizationProtocol();
    }

    public void cancel() {
        this.status = InvoiceStatus.CANCELLED;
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

    public AccessKey getAccessKey() {
        return new AccessKey(accessKey);
    }

    public int getSeries() {
        return series;
    }

    public int getNumber() {
        return number;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public BigDecimal getProductsAmount() {
        return productsAmount;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public String getOrderReference() {
        return orderReference;
    }

    public String getAuthorizationProtocol() {
        return authorizationProtocol;
    }

    public InvoiceStatus getStatus() {
        return status;
    }
}
