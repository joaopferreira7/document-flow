package com.documentflow.registry;

import com.documentflow.registry.domain.Company;
import com.documentflow.shared.taxid.Cnpj;
import java.util.UUID;

public record CompanyView(UUID id, String taxId, String taxIdFormatted, String legalName, String tradeName,
        boolean active) {

    static CompanyView of(Company c) {
        return new CompanyView(c.getId(), c.getTaxId(), new Cnpj(c.getTaxId()).formatted(), c.getLegalName(),
                c.getTradeName(), c.isActive());
    }
}
