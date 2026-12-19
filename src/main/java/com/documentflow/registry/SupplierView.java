package com.documentflow.registry;

import com.documentflow.registry.domain.BusinessPartner;
import com.documentflow.shared.taxid.TaxId;
import java.util.UUID;

public record SupplierView(UUID id, TaxId.Type taxIdType, String taxId, String taxIdFormatted, String legalName) {

    static SupplierView of(BusinessPartner partner) {
        TaxId taxId = partner.getTaxId();
        return new SupplierView(partner.getId(), taxId.type(), taxId.value(), taxId.formatted(),
                partner.getLegalName());
    }
}
