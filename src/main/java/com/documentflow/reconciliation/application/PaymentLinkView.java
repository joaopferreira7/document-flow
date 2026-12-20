package com.documentflow.reconciliation.application;

import com.documentflow.reconciliation.domain.PaymentLink;
import com.documentflow.reconciliation.matching.MatchMethod;
import java.math.BigDecimal;
import java.util.UUID;

public record PaymentLinkView(UUID id, UUID paymentId, UUID invoiceId, BigDecimal allocatedAmount,
        MatchMethod matchMethod) {

    static PaymentLinkView of(PaymentLink l) {
        return new PaymentLinkView(l.getId(), l.getPaymentId(), l.getInvoiceId(), l.getAllocatedAmount(),
                l.getMatchMethod());
    }
}
