package com.documentflow.records.application;

import com.documentflow.records.domain.Invoice;
import com.documentflow.records.domain.InvoiceStatus;
import com.documentflow.registry.SupplierView;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Uma nota na listagem. {@code documentId} é o arquivo de onde vieram os dados. */
public record InvoiceView(UUID id, String accessKey, int series, int number, InvoiceStatus status, Instant issuedAt,
        BigDecimal productsAmount, BigDecimal totalAmount, String orderReference, UUID companyId,
        SupplierView supplier, UUID documentId) {

    static InvoiceView of(Invoice i, SupplierView supplier) {
        return new InvoiceView(i.getId(), i.getAccessKey().value(), i.getSeries(), i.getNumber(), i.getStatus(),
                i.getIssuedAt(), i.getProductsAmount(), i.getTotalAmount(), i.getOrderReference(), i.getCompanyId(),
                supplier, i.getSourceDocumentId());
    }
}
