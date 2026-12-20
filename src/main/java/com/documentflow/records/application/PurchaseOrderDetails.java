package com.documentflow.records.application;

import com.documentflow.records.PurchaseOrderContent;
import com.documentflow.records.domain.PurchaseOrder;
import com.documentflow.records.domain.PurchaseOrderItem;
import com.documentflow.registry.SupplierView;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record PurchaseOrderDetails(UUID id, String orderNumber, LocalDate issueDate, LocalDate expectedDeliveryDate,
        BigDecimal totalAmount, UUID companyId, SupplierView supplier, UUID documentId, List<Item> items) {

    public record Item(UUID id, int lineNumber, String itemCode, String gtin, String description, String unit,
            BigDecimal quantity, BigDecimal unitPrice, BigDecimal totalAmount) {
    }

    static PurchaseOrderDetails of(PurchaseOrder o, SupplierView supplier, List<PurchaseOrderItem> rows) {
        return new PurchaseOrderDetails(o.getId(), o.getOrderNumber(), o.getIssueDate(), o.getExpectedDeliveryDate(),
                o.getTotalAmount(), o.getCompanyId(), supplier, o.getSourceDocumentId(),
                rows.stream().map(PurchaseOrderDetails::item).toList());
    }

    private static Item item(PurchaseOrderItem row) {
        PurchaseOrderContent.Item c = row.content();
        return new Item(row.getId(), c.lineNumber(), c.itemCode(), c.gtin(), c.description(), c.unit(),
                Decimals.plain(c.quantity()), Decimals.plain(c.unitPrice()), c.totalAmount());
    }
}
