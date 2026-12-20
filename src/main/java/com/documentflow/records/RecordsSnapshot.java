package com.documentflow.records;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Tudo o que a conferência compara, de todos os registros da organização atual, numa leitura só.
 * Quem monta é o {@link RecordsLookup}.
 */
public record RecordsSnapshot(List<Invoice> invoices, List<Order> orders, List<Payment> payments) {

    /**
     * @param sourceDocumentId de onde vieram os dados
     * @param resubmissions    outros arquivos com a mesma chave
     */
    public record Invoice(UUID id, UUID companyId, UUID supplierId, UUID sourceDocumentId, String accessKey,
            int series, int number, Instant issuedAt, BigDecimal totalAmount, boolean active, String orderReference,
            List<InvoiceItem> items, List<Installment> installments, List<Resubmission> resubmissions) {
    }

    /** @param discountAmount zero também quando a nota foi lida antes de o desconto ser extraído */
    public record InvoiceItem(UUID id, int lineNumber, String unit, BigDecimal quantity, BigDecimal unitPrice,
            BigDecimal totalAmount, BigDecimal discountAmount, boolean inProductsTotal, String orderReference) {
    }

    public record Installment(int seq, LocalDate dueDate, BigDecimal amount) {
    }

    public record Resubmission(UUID documentId, boolean contentDiffers, BigDecimal totalAmount) {
    }

    public record Order(UUID id, UUID companyId, UUID supplierId, String orderNumber, LocalDate expectedDeliveryDate,
            BigDecimal totalAmount, List<OrderItem> items) {
    }

    public record OrderItem(UUID id, int lineNumber, String unit, BigDecimal quantity, BigDecimal unitPrice) {
    }

    public record Payment(UUID id, UUID companyId, UUID supplierId, String externalReference, LocalDate paymentDate,
            BigDecimal amount, String invoiceAccessKey, Integer invoiceNumber) {
    }
}
