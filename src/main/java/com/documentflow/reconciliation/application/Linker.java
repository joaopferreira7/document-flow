package com.documentflow.reconciliation.application;

import com.documentflow.reconciliation.domain.InvoiceItemLink;
import com.documentflow.reconciliation.domain.InvoiceOrderLink;
import com.documentflow.reconciliation.domain.Link;
import com.documentflow.reconciliation.domain.PaymentLink;
import com.documentflow.reconciliation.matching.InvoiceMatcher;
import com.documentflow.reconciliation.matching.MatchMethod;
import com.documentflow.reconciliation.matching.PaymentMatcher;
import com.documentflow.reconciliation.persistence.InvoiceItemLinkRepository;
import com.documentflow.reconciliation.persistence.InvoiceOrderLinkRepository;
import com.documentflow.reconciliation.persistence.PaymentLinkRepository;
import com.documentflow.records.RecordsLookup;
import com.documentflow.records.RecordsLookup.InvoiceFacts;
import com.documentflow.records.RecordsLookup.OrderFacts;
import com.documentflow.records.RecordsLookup.PaymentFacts;
import com.documentflow.registry.ItemCodeService;
import com.documentflow.shared.tenant.TenantContext;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deixa os vínculos automáticos como os casadores dizem que eles devem estar. O que um usuário criou
 * ou desfez não muda, e um vínculo que continua valendo mantém o id.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class Linker {

    private static final int BATCH = 1000;

    private final RecordsLookup records;
    private final ItemCodeService itemCodes;
    private final InvoiceOrderLinkRepository orderLinks;
    private final InvoiceItemLinkRepository itemLinks;
    private final PaymentLinkRepository paymentLinks;
    private final JdbcClient jdbc;

    Linker(RecordsLookup records, ItemCodeService itemCodes, InvoiceOrderLinkRepository orderLinks,
            InvoiceItemLinkRepository itemLinks, PaymentLinkRepository paymentLinks, JdbcClient jdbc) {
        this.records = records;
        this.itemCodes = itemCodes;
        this.orderLinks = orderLinks;
        this.itemLinks = itemLinks;
        this.paymentLinks = paymentLinks;
        this.jdbc = jdbc;
    }

    /**
     * Uma vinculação por vez em cada organização, até o fim da transação: duas ao mesmo tempo, ou uma
     * junto com a decisão de um usuário, leriam o estado antigo.
     */
    void lock() {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))")
                .param("key", "links:" + TenantContext.current())
                .query((rs, row) -> true).single();
    }

    /** Vincula o que um documento trouxe e o que já estava no sistema esperando por ele. */
    void relinkImported(UUID documentId) {
        lock();
        RecordsLookup.Imported imported = records.importedBy(documentId);

        Set<UUID> invoiceIds = new HashSet<>(imported.invoiceIds());
        inBatches(imported.orderIds(), batch -> {
            invoiceIds.addAll(records.invoiceIdsReferencing(records.orders(batch)));
            // um pedido vinculado à mão pode ter ganhado ou trocado itens
            orderLinks.findByPurchaseOrderIdIn(batch).forEach(link -> invoiceIds.add(link.getInvoiceId()));
        });
        relinkInvoices(invoiceIds);

        Set<UUID> paymentIds = new HashSet<>(imported.paymentIds());
        inBatches(imported.invoiceIds(),
                batch -> paymentIds.addAll(records.paymentIdsReferencing(records.invoices(batch))));
        relinkPayments(paymentIds);
    }

    void relinkInvoices(Collection<UUID> invoiceIds) {
        lock();
        inBatches(invoiceIds, this::relinkInvoiceBatch);
    }

    void relinkPayments(Collection<UUID> paymentIds) {
        lock();
        inBatches(paymentIds, this::relinkPaymentBatch);
    }

    private void relinkInvoiceBatch(List<UUID> ids) {
        List<InvoiceFacts> invoices = records.invoices(ids);
        Map<UUID, List<InvoiceOrderLink>> ofOrders = orderLinks.findByInvoiceIdIn(ids).stream()
                .collect(Collectors.groupingBy(InvoiceOrderLink::getInvoiceId));
        Map<UUID, List<InvoiceItemLink>> ofItems = itemLinks.findByInvoiceIdIn(ids).stream()
                .collect(Collectors.groupingBy(InvoiceItemLink::getInvoiceId));

        Set<String> cited = invoices.stream()
                .flatMap(i -> citedNumbers(i).stream())
                .collect(Collectors.toSet());
        Map<UUID, OrderFacts> orders = new HashMap<>();
        records.ordersByNumbers(invoices.stream().map(InvoiceFacts::companyId).collect(Collectors.toSet()), cited)
                .forEach(o -> orders.put(o.id(), o));
        Set<UUID> manual = ofOrders.values().stream()
                .flatMap(List::stream)
                .filter(Link::isManual)
                .map(InvoiceOrderLink::getPurchaseOrderId)
                .filter(id -> !orders.containsKey(id))
                .collect(Collectors.toSet());
        records.orders(manual).forEach(o -> orders.put(o.id(), o));

        Map<String, List<OrderFacts>> byNumber = orders.values().stream()
                .collect(Collectors.groupingBy(OrderFacts::orderNumber));
        Map<UUID, UUID> orderOfItem = new HashMap<>();
        orders.values().forEach(o -> o.items().forEach(i -> orderOfItem.put(i.id(), o.id())));
        Map<UUID, Map<String, String>> mappings = itemCodes.mappings(
                invoices.stream().map(InvoiceFacts::supplierId).collect(Collectors.toSet()));

        List<Link> obsolete = new ArrayList<>();
        List<InvoiceOrderLink> newOrders = new ArrayList<>();
        List<InvoiceItemLink> newItems = new ArrayList<>();
        for (InvoiceFacts invoice : invoices) {
            List<InvoiceOrderLink> currentOrders = ofOrders.getOrDefault(invoice.id(), List.of());
            List<InvoiceItemLink> currentItems = ofItems.getOrDefault(invoice.id(), List.of());
            InvoiceMatcher.Result wanted = InvoiceMatcher.match(invoice,
                    relevantOrders(invoice, currentOrders, byNumber, orders),
                    mappings.getOrDefault(invoice.supplierId(), Map.of()),
                    decisions(currentOrders, currentItems));

            Set<UUID> missingOrders = new HashSet<>(wanted.orderIds());
            for (InvoiceOrderLink link : currentOrders) {
                if (!missingOrders.remove(link.getPurchaseOrderId()) && link.isAutomatic()) {
                    obsolete.add(link);
                }
            }
            missingOrders.forEach(orderId -> newOrders.add(new InvoiceOrderLink(TenantContext.current(),
                    invoice.id(), orderId, MatchMethod.ORDER_REFERENCE)));

            Map<InvoiceMatcher.Pair, MatchMethod> missingItems = wanted.items().stream()
                    .collect(Collectors.toMap(m -> new InvoiceMatcher.Pair(m.invoiceItemId(), m.orderItemId()),
                            InvoiceMatcher.ItemMatch::method));
            for (InvoiceItemLink link : currentItems) {
                InvoiceMatcher.Pair pair = new InvoiceMatcher.Pair(link.getInvoiceItemId(),
                        link.getPurchaseOrderItemId());
                if (!link.isAutomatic()) {
                    missingItems.remove(pair);
                } else if (!missingItems.remove(pair, link.getMatchMethod())) {
                    obsolete.add(link);
                }
            }
            missingItems.forEach((pair, method) -> newItems.add(new InvoiceItemLink(TenantContext.current(),
                    invoice.id(), pair.invoiceItemId(), orderOfItem.get(pair.orderItemId()), pair.orderItemId(),
                    method)));
        }
        delete(obsolete);
        orderLinks.saveAll(newOrders);
        itemLinks.saveAll(newItems);
    }

    private void relinkPaymentBatch(List<UUID> ids) {
        List<PaymentFacts> payments = records.payments(ids);
        Map<UUID, List<PaymentLink>> links = paymentLinks.findByPaymentIdIn(ids).stream()
                .collect(Collectors.groupingBy(PaymentLink::getPaymentId));

        Map<String, List<InvoiceFacts>> byKey = records
                .invoicesByAccessKeys(payments.stream().map(PaymentFacts::invoiceAccessKey)
                        .filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.groupingBy(InvoiceFacts::accessKey));
        List<PaymentFacts> byNumberOnly = payments.stream()
                .filter(p -> p.invoiceAccessKey() == null && p.invoiceNumber() != null)
                .toList();
        Map<Integer, List<InvoiceFacts>> byNumber = byNumberOnly.isEmpty() ? Map.of() : records
                .invoicesByNumbers(byNumberOnly.stream().map(PaymentFacts::supplierId).collect(Collectors.toSet()),
                        byNumberOnly.stream().map(PaymentFacts::invoiceNumber).collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.groupingBy(InvoiceFacts::number));

        List<Link> obsolete = new ArrayList<>();
        List<PaymentLink> added = new ArrayList<>();
        for (PaymentFacts payment : payments) {
            List<PaymentLink> current = links.getOrDefault(payment.id(), List.of());
            PaymentMatcher.Match wanted = null;
            // quem tem vínculo feito à mão já disse o que este pagamento quita
            if (current.stream().noneMatch(Link::isManual)) {
                List<InvoiceFacts> candidates = payment.invoiceAccessKey() != null
                        ? byKey.getOrDefault(payment.invoiceAccessKey(), List.of())
                        : payment.invoiceNumber() == null ? List.of()
                                : byNumber.getOrDefault(payment.invoiceNumber(), List.of());
                wanted = PaymentMatcher.match(payment, candidates, current.stream()
                        .filter(Link::isRejected)
                        .map(PaymentLink::getInvoiceId)
                        .collect(Collectors.toSet())).orElse(null);
            }
            boolean kept = false;
            for (PaymentLink link : current) {
                if (!link.isAutomatic()) {
                    continue;
                }
                if (wanted != null && wanted.invoiceId().equals(link.getInvoiceId())
                        && wanted.method() == link.getMatchMethod()) {
                    link.allocate(payment.amount());
                    kept = true;
                } else {
                    obsolete.add(link);
                }
            }
            if (wanted != null && !kept) {
                added.add(new PaymentLink(TenantContext.current(), payment.id(), wanted.invoiceId(),
                        payment.amount(), wanted.method()));
            }
        }
        delete(obsolete);
        paymentLinks.saveAll(added);
    }

    /** Apaga e grava na hora: o vínculo novo pode ocupar o lugar do que saiu. */
    private void delete(List<Link> obsolete) {
        for (Link link : obsolete) {
            switch (link) {
                case InvoiceOrderLink l -> orderLinks.delete(l);
                case InvoiceItemLink l -> itemLinks.delete(l);
                case PaymentLink l -> paymentLinks.delete(l);
                default -> throw new IllegalStateException("Tipo de vínculo sem repositório");
            }
        }
        if (!obsolete.isEmpty()) {
            orderLinks.flush();
        }
    }

    private static Set<String> citedNumbers(InvoiceFacts invoice) {
        return Stream.concat(Stream.of(invoice.orderReference()),
                        invoice.items().stream().map(RecordsLookup.InvoiceItemFacts::orderReference))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    /** Os pedidos que a nota cita e os vinculados à mão; o casador escolhe entre eles. */
    private static List<OrderFacts> relevantOrders(InvoiceFacts invoice, List<InvoiceOrderLink> links,
            Map<String, List<OrderFacts>> byNumber, Map<UUID, OrderFacts> byId) {
        return Stream.concat(
                        citedNumbers(invoice).stream()
                                .flatMap(number -> byNumber.getOrDefault(number, List.of()).stream())
                                .filter(o -> o.companyId().equals(invoice.companyId())),
                        links.stream()
                                .filter(Link::isManual)
                                .map(link -> byId.get(link.getPurchaseOrderId()))
                                .filter(Objects::nonNull))
                .distinct()
                .toList();
    }

    private static InvoiceMatcher.Decisions decisions(List<InvoiceOrderLink> orders, List<InvoiceItemLink> items) {
        return new InvoiceMatcher.Decisions(
                orders.stream().filter(Link::isManual).map(InvoiceOrderLink::getPurchaseOrderId)
                        .collect(Collectors.toSet()),
                orders.stream().filter(Link::isRejected).map(InvoiceOrderLink::getPurchaseOrderId)
                        .collect(Collectors.toSet()),
                items.stream().filter(Link::isManual).map(InvoiceItemLink::getInvoiceItemId)
                        .collect(Collectors.toSet()),
                items.stream().filter(Link::isRejected)
                        .map(l -> new InvoiceMatcher.Pair(l.getInvoiceItemId(), l.getPurchaseOrderItemId()))
                        .collect(Collectors.toSet()));
    }

    private static void inBatches(Collection<UUID> ids, Consumer<List<UUID>> work) {
        List<UUID> all = new ArrayList<>(ids);
        for (int from = 0; from < all.size(); from += BATCH) {
            work.accept(all.subList(from, Math.min(from + BATCH, all.size())));
        }
    }
}
