package com.documentflow.records.application;

import com.documentflow.records.InvoiceContent;
import com.documentflow.records.domain.Invoice;
import com.documentflow.records.domain.InvoiceCancellation;
import com.documentflow.records.domain.InvoiceInstallment;
import com.documentflow.records.domain.InvoiceItem;
import com.documentflow.records.domain.InvoiceStatus;
import com.documentflow.registry.SupplierView;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A nota inteira. Itens (até 990) e parcelas (até 120) têm limite no leiaute, por isso vêm juntos. Os
 * registros internos repetem "Invoice" no nome porque o OpenAPI só usa o nome simples.
 */
public record InvoiceDetails(UUID id, String accessKey, int series, int number, InvoiceStatus status,
        Instant issuedAt, BigDecimal productsAmount, BigDecimal totalAmount, String orderReference,
        String authorizationProtocol, UUID companyId, SupplierView supplier, UUID documentId,
        InvoiceCancellationView cancellation, List<InvoiceItemView> items,
        List<InvoiceInstallmentView> installments) {

    public record InvoiceCancellationView(Instant cancelledAt, String protocol, UUID documentId) {
    }

    public record InvoiceItemView(UUID id, int lineNumber, String supplierCode, String gtin, String description,
            String ncm, String cfop, String unit, BigDecimal quantity, BigDecimal unitPrice, BigDecimal totalAmount,
            boolean inProductsTotal, String orderReference, Integer orderLineReference) {
    }

    public record InvoiceInstallmentView(String number, LocalDate dueDate, BigDecimal amount) {
    }

    static InvoiceDetails of(Invoice i, SupplierView supplier, InvoiceCancellation cancellation,
            List<InvoiceItem> items, List<InvoiceInstallment> installments) {
        return new InvoiceDetails(i.getId(), i.getAccessKey().value(), i.getSeries(), i.getNumber(), i.getStatus(),
                i.getIssuedAt(), i.getProductsAmount(), i.getTotalAmount(), i.getOrderReference(),
                i.getAuthorizationProtocol(), i.getCompanyId(), supplier, i.getSourceDocumentId(),
                cancellation == null ? null : new InvoiceCancellationView(cancellation.getCancelledAt(),
                        cancellation.getProtocol(), cancellation.getDocumentId()),
                items.stream().map(InvoiceDetails::item).toList(),
                installments.stream().map(InvoiceDetails::installment).toList());
    }

    private static InvoiceItemView item(InvoiceItem row) {
        InvoiceContent.Item c = row.content();
        return new InvoiceItemView(row.getId(), c.lineNumber(), c.supplierCode(), c.gtin(), c.description(), c.ncm(), c.cfop(),
                c.unit(), plain(c.quantity()), plain(c.unitPrice()), c.totalAmount(), c.inProductsTotal(),
                c.orderReference(), c.orderLineReference());
    }

    private static InvoiceInstallmentView installment(InvoiceInstallment row) {
        InvoiceContent.Installment c = row.content();
        return new InvoiceInstallmentView(c.number(), c.dueDate(), c.amount());
    }

    /** 10,5 em vez de 10,5000000000; e 100 em vez de 1E+2. */
    private static BigDecimal plain(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }
}
