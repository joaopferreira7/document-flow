package com.documentflow.reconciliation.application;

import com.documentflow.reconciliation.domain.InvoiceOrderLink;
import com.documentflow.reconciliation.matching.MatchMethod;
import java.util.UUID;

public record InvoiceOrderLinkView(UUID id, UUID invoiceId, UUID purchaseOrderId, MatchMethod matchMethod) {

    static InvoiceOrderLinkView of(InvoiceOrderLink l) {
        return new InvoiceOrderLinkView(l.getId(), l.getInvoiceId(), l.getPurchaseOrderId(), l.getMatchMethod());
    }
}
