package com.documentflow.registry.domain;

import com.documentflow.shared.persistence.TenantEntity;
import com.documentflow.shared.taxid.Cnpj;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.UUID;

/** CNPJ próprio da organização: os documentos são conferidos contra estas empresas. */
@Entity
@Table(name = "company")
public class Company extends TenantEntity {

    @Column(name = "tax_id", nullable = false, length = 14, updatable = false)
    private String taxId;

    @Column(name = "legal_name", nullable = false, length = 150)
    private String legalName;

    @Column(name = "trade_name", length = 150)
    private String tradeName;

    @Column(nullable = false)
    private boolean active;

    @Version
    private long version;

    protected Company() {
    }

    public Company(UUID organizationId, Cnpj taxId, String legalName, String tradeName) {
        super(organizationId);
        this.taxId = taxId.value();
        this.legalName = legalName.strip();
        this.tradeName = tradeName == null || tradeName.isBlank() ? null : tradeName.strip();
        this.active = true;
    }

    public void rename(String legalName, String tradeName) {
        if (legalName != null) {
            this.legalName = legalName.strip();
        }
        if (tradeName != null) {
            this.tradeName = tradeName.isBlank() ? null : tradeName.strip();
        }
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public String getTaxId() {
        return taxId;
    }

    public String getLegalName() {
        return legalName;
    }

    public String getTradeName() {
        return tradeName;
    }

    public boolean isActive() {
        return active;
    }
}
