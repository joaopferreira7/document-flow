package com.documentflow.registry.domain;

import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "item_code_mapping")
public class ItemCodeMapping extends TenantEntity {

    @Column(name = "business_partner_id", nullable = false, updatable = false)
    private UUID supplierId;

    @Column(name = "supplier_code", nullable = false, length = 60, updatable = false)
    private String supplierCode;

    @Column(name = "internal_code", nullable = false, length = 60)
    private String internalCode;

    protected ItemCodeMapping() {
    }

    public ItemCodeMapping(UUID organizationId, UUID supplierId, String supplierCode) {
        super(organizationId);
        this.supplierId = supplierId;
        this.supplierCode = supplierCode;
    }

    public void mapTo(String internalCode) {
        this.internalCode = internalCode;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public String getSupplierCode() {
        return supplierCode;
    }

    public String getInternalCode() {
        return internalCode;
    }
}
