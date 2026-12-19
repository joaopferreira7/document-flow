package com.documentflow.registry.domain;

import com.documentflow.shared.persistence.TenantEntity;
import com.documentflow.shared.taxid.TaxId;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

/** Fornecedor: quem emite a nota e recebe o pagamento. Criado só pela importação, numa instrução SQL. */
@Entity
@Table(name = "business_partner")
public class BusinessPartner extends TenantEntity {

    @Column(name = "tax_id", nullable = false, length = 14, updatable = false)
    private String taxId;

    @Enumerated(EnumType.STRING)
    @Column(name = "tax_id_type", nullable = false, length = 4, updatable = false)
    private TaxId.Type taxIdType;

    @Column(name = "legal_name", nullable = false, length = 150, updatable = false)
    private String legalName;

    protected BusinessPartner() {
    }

    public TaxId getTaxId() {
        return TaxId.of(taxIdType, taxId);
    }

    public String getLegalName() {
        return legalName;
    }
}
