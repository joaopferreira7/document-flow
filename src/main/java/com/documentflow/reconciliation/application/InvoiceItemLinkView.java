package com.documentflow.reconciliation.application;

import com.documentflow.reconciliation.domain.InvoiceItemLink;
import com.documentflow.reconciliation.matching.MatchMethod;
import java.util.UUID;

public record InvoiceItemLinkView(UUID id, UUID invoiceId, UUID invoiceItemId, UUID purchaseOrderId,
        UUID purchaseOrderItemId, MatchMethod matchMethod) {

    static InvoiceItemLinkView of(InvoiceItemLink l) {
        return new InvoiceItemLinkView(l.getId(), l.getInvoiceId(), l.getInvoiceItemId(), l.getPurchaseOrderId(),
                l.getPurchaseOrderItemId(), l.getMatchMethod());
    }
}
