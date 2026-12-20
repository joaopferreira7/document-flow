package com.documentflow.records;

import java.util.Comparator;
import com.documentflow.records.persistence.InvoiceSourceRepository;
import com.documentflow.records.persistence.InvoiceInstallmentRepository;
import com.documentflow.records.domain.InvoiceSource;
import com.documentflow.records.domain.InvoiceInstallment;
import com.documentflow.records.domain.Invoice;
import com.documentflow.records.domain.InvoiceCancellation;
import com.documentflow.records.domain.InvoiceItem;
import com.documentflow.records.domain.InvoiceStatus;
import com.documentflow.records.domain.Payment;
import com.documentflow.records.domain.PurchaseOrder;
import com.documentflow.records.domain.PurchaseOrderItem;
import com.documentflow.records.persistence.InvoiceCancellationRepository;
import com.documentflow.records.persistence.InvoiceItemRepository;
import com.documentflow.records.persistence.InvoiceRepository;
import com.documentflow.records.persistence.PaymentRepository;
import com.documentflow.records.persistence.PurchaseOrderItemRepository;
import com.documentflow.records.persistence.PurchaseOrderRepository;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * O que os outros módulos precisam saber dos registros para vinculá-los, sempre da organização atual.
 * Um id de outra organização simplesmente não é encontrado. As consultas recebem coleções porque um
 * CSV mexe em milhares de registros de uma vez.
 */
@Service
@Transactional(readOnly = true)
public class RecordsLookup {

    public record InvoiceFacts(UUID id, UUID companyId, UUID supplierId, String accessKey, int number,
            boolean active, String orderReference, List<InvoiceItemFacts> items) {
    }

    public record InvoiceItemFacts(UUID id, int lineNumber, String supplierCode, String gtin, String orderReference,
            Integer orderLineReference) {
    }

    public record OrderFacts(UUID id, UUID companyId, String orderNumber, List<OrderItemFacts> items) {
    }

    public record OrderItemFacts(UUID id, int lineNumber, String itemCode, String gtin) {
    }

    public record PaymentFacts(UUID id, UUID companyId, UUID supplierId, BigDecimal amount, String invoiceAccessKey,
            Integer invoiceNumber) {
    }

    /** Os registros que um documento trouxe ou alterou. */
    public record Imported(Set<UUID> invoiceIds, Set<UUID> orderIds, Set<UUID> paymentIds) {
    }

    /** Quem é o fornecedor de um registro e como ele é chamado numa planilha. */
    public record Reference(UUID supplierId, String label) {
    }

    /** As referências de notas (número), pedidos (número) e pagamentos (referência externa). */
    public record References(Map<UUID, Reference> invoices, Map<UUID, Reference> orders,
            Map<UUID, Reference> payments) {
    }

    /** O PostgreSQL limita quantos parâmetros cabem numa consulta. */
    private static final int BATCH = 1000;

    private final InvoiceRepository invoices;
    private final InvoiceItemRepository invoiceItems;
    private final InvoiceCancellationRepository cancellations;
    private final PurchaseOrderRepository orders;
    private final PurchaseOrderItemRepository orderItems;
    private final PaymentRepository payments;
    private final InvoiceInstallmentRepository installments;
    private final InvoiceSourceRepository sources;

    RecordsLookup(InvoiceRepository invoices, InvoiceItemRepository invoiceItems,
            InvoiceCancellationRepository cancellations, PurchaseOrderRepository orders,
            PurchaseOrderItemRepository orderItems, PaymentRepository payments,
            InvoiceInstallmentRepository installments, InvoiceSourceRepository sources) {
        this.invoices = invoices;
        this.invoiceItems = invoiceItems;
        this.cancellations = cancellations;
        this.orders = orders;
        this.orderItems = orderItems;
        this.payments = payments;
        this.installments = installments;
        this.sources = sources;
    }

    public Imported importedBy(UUID documentId) {
        Set<UUID> invoiceIds = invoices.findBySourceDocumentId(documentId).stream().map(Invoice::getId)
                .collect(Collectors.toCollection(HashSet::new));
        // o cancelamento muda a situação da nota que ele cita
        cancellations.findByDocumentId(documentId).stream()
                .map(InvoiceCancellation::getAccessKey)
                .forEach(key -> invoices.findByAccessKey(key).ifPresent(i -> invoiceIds.add(i.getId())));
        return new Imported(invoiceIds,
                orders.findBySourceDocumentId(documentId).stream().map(PurchaseOrder::getId)
                        .collect(Collectors.toSet()),
                payments.findBySourceDocumentId(documentId).stream().map(Payment::getId).collect(Collectors.toSet()));
    }

    public List<InvoiceFacts> invoices(Collection<UUID> ids) {
        return facts(invoices.findAllById(ids));
    }

    public List<InvoiceFacts> invoicesByAccessKeys(Collection<String> accessKeys) {
        return facts(invoices.findByAccessKeyIn(accessKeys));
    }

    /** Sem os itens: quem casa pagamento com nota não precisa deles. */
    public List<InvoiceFacts> invoicesByNumbers(Collection<UUID> supplierIds, Collection<Integer> numbers) {
        return invoices.findBySupplierIdInAndNumberIn(supplierIds, numbers).stream()
                .map(i -> facts(i, List.of()))
                .toList();
    }

    /** As notas que citam um destes pedidos, no cabeçalho ou num item. */
    public Set<UUID> invoiceIdsReferencing(Collection<OrderFacts> cited) {
        if (cited.isEmpty()) {
            return Set.of();
        }
        Set<UUID> companyIds = cited.stream().map(OrderFacts::companyId).collect(Collectors.toSet());
        Set<String> numbers = cited.stream().map(OrderFacts::orderNumber).collect(Collectors.toSet());
        Set<UUID> ids = invoices.findByCompanyIdInAndOrderReferenceIn(companyIds, numbers).stream()
                .map(Invoice::getId)
                .collect(Collectors.toCollection(HashSet::new));
        invoiceItems.findByOrderReferenceIn(numbers).forEach(item -> ids.add(item.getInvoiceId()));
        return ids;
    }

    public Set<UUID> invoiceIdsOfSupplierCode(UUID supplierId, String supplierCode) {
        return invoiceItems.findInvoiceIdsBySupplierAndCode(supplierId, supplierCode);
    }

    /** Os pagamentos que citam uma destas notas, pela chave ou pelo número. */
    public Set<UUID> paymentIdsReferencing(Collection<InvoiceFacts> cited) {
        if (cited.isEmpty()) {
            return Set.of();
        }
        Set<UUID> ids = payments
                .findByInvoiceAccessKeyIn(cited.stream().map(InvoiceFacts::accessKey).collect(Collectors.toSet()))
                .stream()
                .map(Payment::getId)
                .collect(Collectors.toCollection(HashSet::new));
        payments.findBySupplierIdInAndInvoiceNumberIn(
                        cited.stream().map(InvoiceFacts::supplierId).collect(Collectors.toSet()),
                        cited.stream().map(InvoiceFacts::number).collect(Collectors.toSet()))
                .forEach(p -> ids.add(p.getId()));
        return ids;
    }

    public List<OrderFacts> orders(Collection<UUID> ids) {
        return orderFacts(orders.findAllById(ids));
    }

    public List<OrderFacts> ordersByNumbers(Collection<UUID> companyIds, Collection<String> orderNumbers) {
        return orderNumbers.isEmpty() ? List.of()
                : orderFacts(orders.findByCompanyIdInAndOrderNumberIn(companyIds, orderNumbers));
    }

    public List<PaymentFacts> payments(Collection<UUID> ids) {
        return payments.findAllById(ids).stream()
                .map(p -> new PaymentFacts(p.getId(), p.getCompanyId(), p.getSupplierId(), p.getAmount(),
                        p.getInvoiceAccessKey(), p.getInvoiceNumber()))
                .toList();
    }

    /** Ids nulos e repetidos são ignorados. */
    public References references(Collection<UUID> invoiceIds, Collection<UUID> orderIds,
            Collection<UUID> paymentIds) {
        return new References(
                references(invoiceIds, invoices::findAllById, Invoice::getId,
                        i -> new Reference(i.getSupplierId(), Integer.toString(i.getNumber()))),
                references(orderIds, orders::findAllById, PurchaseOrder::getId,
                        o -> new Reference(o.getSupplierId(), o.getOrderNumber())),
                references(paymentIds, payments::findAllById, Payment::getId,
                        p -> new Reference(p.getSupplierId(), p.getExternalReference())));
    }

    private static <T> Map<UUID, Reference> references(Collection<UUID> ids, Function<List<UUID>, List<T>> load,
            Function<T, UUID> id, Function<T, Reference> reference) {
        List<UUID> wanted = ids.stream().filter(Objects::nonNull).distinct().toList();
        Map<UUID, Reference> found = new HashMap<>();
        for (int from = 0; from < wanted.size(); from += BATCH) {
            load.apply(wanted.subList(from, Math.min(from + BATCH, wanted.size())))
                    .forEach(t -> found.put(id.apply(t), reference.apply(t)));
        }
        return found;
    }

    /** Todos os registros da organização atual, para a conferência. */
    public RecordsSnapshot snapshot() {
        Map<UUID, List<InvoiceItem>> itemsOfInvoice = invoiceItems.findAllBy().stream()
                .collect(Collectors.groupingBy(InvoiceItem::getInvoiceId));
        Map<UUID, List<InvoiceInstallment>> installmentsOf = installments.findAllBy().stream()
                .collect(Collectors.groupingBy(InvoiceInstallment::getInvoiceId));
        Map<UUID, List<InvoiceSource>> sourcesOf = sources.findAllBy().stream()
                .collect(Collectors.groupingBy(InvoiceSource::getInvoiceId));
        Map<UUID, List<PurchaseOrderItem>> itemsOfOrder = orderItems.findAllBy().stream()
                .collect(Collectors.groupingBy(PurchaseOrderItem::getPurchaseOrderId));
        return new RecordsSnapshot(
                invoices.findAllBy().stream()
                        .map(i -> snapshot(i, itemsOfInvoice.getOrDefault(i.getId(), List.of()),
                                installmentsOf.getOrDefault(i.getId(), List.of()),
                                sourcesOf.getOrDefault(i.getId(), List.of())))
                        .toList(),
                orders.findAllBy().stream()
                        .map(o -> new RecordsSnapshot.Order(o.getId(), o.getCompanyId(), o.getSupplierId(),
                                o.getOrderNumber(), o.getExpectedDeliveryDate(), o.getTotalAmount(),
                                itemsOfOrder.getOrDefault(o.getId(), List.of()).stream()
                                        .map(row -> {
                                            PurchaseOrderContent.Item c = row.content();
                                            return new RecordsSnapshot.OrderItem(row.getId(), c.lineNumber(),
                                                    c.unit(), c.quantity(), c.unitPrice());
                                        })
                                        .toList()))
                        .toList(),
                payments.findAllBy().stream()
                        .map(p -> new RecordsSnapshot.Payment(p.getId(), p.getCompanyId(), p.getSupplierId(),
                                p.getExternalReference(), p.getPaymentDate(), p.getAmount(), p.getInvoiceAccessKey(),
                                p.getInvoiceNumber()))
                        .toList());
    }

    private static RecordsSnapshot.Invoice snapshot(Invoice i, List<InvoiceItem> items,
            List<InvoiceInstallment> installments, List<InvoiceSource> sources) {
        return new RecordsSnapshot.Invoice(i.getId(), i.getCompanyId(), i.getSupplierId(), i.getSourceDocumentId(),
                i.getAccessKey().value(), i.getSeries(), i.getNumber(), i.getIssuedAt(), i.getTotalAmount(),
                i.getStatus() == InvoiceStatus.ACTIVE, i.getOrderReference(),
                items.stream()
                        .sorted(Comparator.comparingInt(InvoiceItem::getLineNumber))
                        .map(row -> {
                            InvoiceContent.Item c = row.content();
                            return new RecordsSnapshot.InvoiceItem(row.getId(), c.lineNumber(), c.unit(), c.quantity(),
                                    c.unitPrice(), c.totalAmount(),
                                    c.discountAmount() == null ? BigDecimal.ZERO : c.discountAmount(),
                                    c.inProductsTotal(), c.orderReference());
                        })
                        .toList(),
                installments.stream()
                        .sorted(Comparator.comparingInt(InvoiceInstallment::getSeq))
                        .map(row -> new RecordsSnapshot.Installment(row.getSeq(), row.content().dueDate(),
                                row.content().amount()))
                        .toList(),
                sources.stream()
                        .filter(s -> !s.getDocumentId().equals(i.getSourceDocumentId()))
                        .map(s -> new RecordsSnapshot.Resubmission(s.getDocumentId(), s.isContentDiffers(),
                                s.getTotalAmount()))
                        .toList());
    }

    /**
     * As organizações que têm o que conferir. Só faz sentido fora do contexto de uma organização: quem
     * chama é a conferência diária.
     */
    public Set<UUID> organizationsWithRecords() {
        Set<UUID> ids = new HashSet<>(invoices.findOrganizationIds());
        ids.addAll(orders.findOrganizationIds());
        ids.addAll(payments.findOrganizationIds());
        return ids;
    }

    public Optional<UUID> invoiceIdOfItem(UUID invoiceItemId) {
        return invoiceItems.findById(invoiceItemId).map(InvoiceItem::getInvoiceId);
    }

    public Optional<UUID> orderIdOfItem(UUID orderItemId) {
        return orderItems.findById(orderItemId).map(PurchaseOrderItem::getPurchaseOrderId);
    }

    private List<InvoiceFacts> facts(List<Invoice> found) {
        Map<UUID, List<InvoiceItem>> items = invoiceItems
                .findByInvoiceIdInOrderByLineNumber(found.stream().map(Invoice::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(InvoiceItem::getInvoiceId));
        return found.stream().map(i -> facts(i, items.getOrDefault(i.getId(), List.of()))).toList();
    }

    private static InvoiceFacts facts(Invoice i, List<InvoiceItem> items) {
        return new InvoiceFacts(i.getId(), i.getCompanyId(), i.getSupplierId(), i.getAccessKey().value(),
                i.getNumber(), i.getStatus() == InvoiceStatus.ACTIVE, i.getOrderReference(),
                items.stream().map(item -> {
                    InvoiceContent.Item c = item.content();
                    return new InvoiceItemFacts(item.getId(), c.lineNumber(), c.supplierCode(), c.gtin(),
                            c.orderReference(), c.orderLineReference());
                }).toList());
    }

    private List<OrderFacts> orderFacts(List<PurchaseOrder> found) {
        Map<UUID, List<PurchaseOrderItem>> items = orderItems
                .findByPurchaseOrderIdInOrderByLineNumber(found.stream().map(PurchaseOrder::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(PurchaseOrderItem::getPurchaseOrderId));
        return found.stream()
                .map(o -> new OrderFacts(o.getId(), o.getCompanyId(), o.getOrderNumber(),
                        items.getOrDefault(o.getId(), List.of()).stream()
                                .map(i -> new OrderItemFacts(i.getId(), i.getLineNumber(), i.getItemCode(),
                                        i.getGtin()))
                                .toList()))
                .toList();
    }
}
