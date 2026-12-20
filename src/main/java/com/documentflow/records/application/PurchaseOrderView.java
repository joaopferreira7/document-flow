package com.documentflow.records.application;

import com.documentflow.records.domain.PurchaseOrder;
import com.documentflow.registry.SupplierView;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Um pedido na listagem. {@code documentId} é o arquivo de onde vieram os dados. */
public record PurchaseOrderView(UUID id, String orderNumber, LocalDate issueDate, LocalDate expectedDeliveryDate,
        BigDecimal totalAmount, UUID companyId, SupplierView supplier, UUID documentId) {

    static PurchaseOrderView of(PurchaseOrder o, SupplierView supplier) {
        return new PurchaseOrderView(o.getId(), o.getOrderNumber(), o.getIssueDate(), o.getExpectedDeliveryDate(),
                o.getTotalAmount(), o.getCompanyId(), supplier, o.getSourceDocumentId());
    }
}
