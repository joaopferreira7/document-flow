package com.documentflow.records.application;

import com.documentflow.records.domain.Payment;
import com.documentflow.registry.SupplierView;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Um pagamento. {@code documentId} é o arquivo de onde vieram os dados. */
public record PaymentView(UUID id, String externalReference, LocalDate paymentDate, BigDecimal amount,
        String invoiceAccessKey, Integer invoiceNumber, UUID companyId, SupplierView supplier, UUID documentId) {

    static PaymentView of(Payment p, SupplierView supplier) {
        return new PaymentView(p.getId(), p.getExternalReference(), p.getPaymentDate(), p.getAmount(),
                p.getInvoiceAccessKey(), p.getInvoiceNumber(), p.getCompanyId(), supplier, p.getSourceDocumentId());
    }
}
