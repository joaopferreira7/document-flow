package com.documentflow.reconciliation.rules;

import com.documentflow.records.RecordsSnapshot;
import com.documentflow.records.RecordsSnapshot.Invoice;
import com.documentflow.records.RecordsSnapshot.InvoiceItem;
import com.documentflow.records.RecordsSnapshot.Order;
import com.documentflow.records.RecordsSnapshot.OrderItem;
import com.documentflow.records.RecordsSnapshot.Payment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** A foto que as regras examinam: os registros da organização, os vínculos ativos e o dia de hoje. */
public final class ReconciliationContext {

    /** @param manual criado por um usuário */
    public record OrderLink(UUID invoiceId, UUID purchaseOrderId, boolean manual) {
    }

    public record ItemLink(UUID invoiceItemId, UUID purchaseOrderItemId) {
    }

    public record PaymentLink(UUID paymentId, UUID invoiceId, BigDecimal allocatedAmount) {
    }

    /** Um DANFE em PDF recebido, com a chave que foi lida nele. */
    public record Danfe(UUID documentId, String accessKey, LocalDate receivedOn) {
    }

    /** Um item de pedido e o pedido dele. */
    record OrderLine(Order order, OrderItem item) {
    }

    private final LocalDate today;
    private final List<Invoice> invoices;
    private final List<Order> orders;
    private final List<Payment> payments;
    private final List<Danfe> danfes;
    private final Map<UUID, Invoice> invoicesById;
    private final Map<UUID, Order> ordersById;
    private final Map<UUID, Payment> paymentsById;
    private final Map<UUID, OrderLine> orderLines = new HashMap<>();
    private final Map<UUID, List<OrderLink>> orderLinks;
    private final Map<UUID, UUID> orderItemOfInvoiceItem;
    private final Map<UUID, List<PaymentLink>> linksByPayment;
    private final Map<UUID, BigDecimal> paidByInvoice = new HashMap<>();
    private final Map<UUID, String> supplierTaxIds;
    private final Map<UUID, String> companyTaxIds;

    public ReconciliationContext(LocalDate today, RecordsSnapshot records, List<OrderLink> orderLinks,
            List<ItemLink> itemLinks, List<PaymentLink> paymentLinks, Map<UUID, String> supplierTaxIds,
            Map<UUID, String> companyTaxIds, List<Danfe> danfes) {
        this.today = today;
        this.danfes = danfes.stream()
                .sorted(Comparator.comparing(Danfe::receivedOn).thenComparing(Danfe::documentId))
                .toList();
        // ordem fixa: a mesma entrada dá sempre as mesmas divergências, com os mesmos representantes
        this.invoices = records.invoices().stream()
                .sorted(Comparator.comparing(Invoice::issuedAt).thenComparing(Invoice::id))
                .toList();
        this.orders = records.orders().stream()
                .sorted(Comparator.comparing(Order::orderNumber).thenComparing(Order::id))
                .toList();
        this.payments = records.payments().stream()
                .sorted(Comparator.comparing(Payment::externalReference).thenComparing(Payment::id))
                .toList();
        this.invoicesById = byId(invoices, Invoice::id);
        this.ordersById = byId(orders, Order::id);
        this.paymentsById = byId(payments, Payment::id);
        orders.forEach(order -> order.items()
                .forEach(item -> orderLines.put(item.id(), new OrderLine(order, item))));
        this.orderLinks = orderLinks.stream().collect(Collectors.groupingBy(OrderLink::invoiceId));
        this.orderItemOfInvoiceItem = itemLinks.stream()
                .collect(Collectors.toMap(ItemLink::invoiceItemId, ItemLink::purchaseOrderItemId));
        this.linksByPayment = paymentLinks.stream()
                .sorted(Comparator.comparing(PaymentLink::invoiceId))
                .collect(Collectors.groupingBy(PaymentLink::paymentId, LinkedHashMap::new, Collectors.toList()));
        this.supplierTaxIds = supplierTaxIds;
        this.companyTaxIds = companyTaxIds;
        sumPaid();
    }

    /**
     * Quanto cada nota recebeu. Um pagamento que um CSV reduziu depois de alocado à mão só conta até o
     * valor dele.
     */
    private void sumPaid() {
        linksByPayment.forEach((paymentId, links) -> {
            Payment payment = paymentsById.get(paymentId);
            if (payment == null) {
                return;
            }
            BigDecimal left = payment.amount();
            for (PaymentLink link : links) {
                BigDecimal counted = link.allocatedAmount().min(left);
                paidByInvoice.merge(link.invoiceId(), counted, BigDecimal::add);
                left = left.subtract(counted);
            }
        });
    }

    LocalDate today() {
        return today;
    }

    List<Invoice> invoices() {
        return invoices;
    }

    /** As que valem: nota cancelada não entra em comparações nem em somas. */
    List<Invoice> activeInvoices() {
        return invoices.stream().filter(Invoice::active).toList();
    }

    List<Order> orders() {
        return orders;
    }

    List<Payment> payments() {
        return payments;
    }

    /** Do mais antigo para o mais novo. */
    List<Danfe> danfes() {
        return danfes;
    }

    Invoice invoice(UUID id) {
        return invoicesById.get(id);
    }

    Order order(UUID id) {
        return ordersById.get(id);
    }

    List<OrderLink> orderLinksOf(UUID invoiceId) {
        return orderLinks.getOrDefault(invoiceId, List.of());
    }

    /** O item de pedido que este item de nota atende, ou nulo. */
    OrderLine orderLineOf(InvoiceItem item) {
        UUID orderItemId = orderItemOfInvoiceItem.get(item.id());
        return orderItemId == null ? null : orderLines.get(orderItemId);
    }

    List<PaymentLink> linksOfPayment(UUID paymentId) {
        return linksByPayment.getOrDefault(paymentId, List.of());
    }

    /** Todas as alocações, por pagamento. */
    Map<UUID, List<PaymentLink>> paymentLinks() {
        return linksByPayment;
    }

    BigDecimal paid(UUID invoiceId) {
        return paidByInvoice.getOrDefault(invoiceId, BigDecimal.ZERO);
    }

    String supplierTaxId(UUID supplierId) {
        return supplierTaxIds.getOrDefault(supplierId, "");
    }

    String companyTaxId(UUID companyId) {
        return companyTaxIds.getOrDefault(companyId, "");
    }

    private static <T> Map<UUID, T> byId(List<T> all, Function<T, UUID> id) {
        Map<UUID, T> map = new HashMap<>();
        all.forEach(t -> map.put(id.apply(t), t));
        return map;
    }
}
