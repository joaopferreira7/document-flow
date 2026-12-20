package com.documentflow.reconciliation.matching;

import com.documentflow.records.RecordsLookup.InvoiceFacts;
import com.documentflow.records.RecordsLookup.InvoiceItemFacts;
import com.documentflow.records.RecordsLookup.OrderFacts;
import com.documentflow.records.RecordsLookup.OrderItemFacts;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Vincula uma nota a pedidos e cada item dela a um item de pedido (docs/ARCHITECTURE.md, seção 7).
 * Não consulta nem grava nada: diz quais vínculos automáticos deveriam existir.
 *
 * <p>Na dúvida, não vincula: um vínculo errado é pior que um ausente.
 */
public final class InvoiceMatcher {

    public record Pair(UUID invoiceItemId, UUID orderItemId) {
    }

    /**
     * O que os usuários já decidiram sobre esta nota. O automático não toca nisso.
     *
     * @param linkedOrders   pedidos vinculados à mão
     * @param rejectedOrders pedidos desvinculados
     * @param manualItems    itens da nota vinculados à mão
     * @param rejectedPairs  pares de itens desvinculados
     */
    public record Decisions(Set<UUID> linkedOrders, Set<UUID> rejectedOrders, Set<UUID> manualItems,
            Set<Pair> rejectedPairs) {

        public static Decisions none() {
            return new Decisions(Set.of(), Set.of(), Set.of(), Set.of());
        }
    }

    public record ItemMatch(UUID invoiceItemId, UUID orderItemId, MatchMethod method) {
    }

    /**
     * @param orderIds pedidos citados pela nota que existem na empresa dela
     * @param items    vínculos de item, sem os que são manuais
     */
    public record Result(Set<UUID> orderIds, List<ItemMatch> items) {
    }

    private InvoiceMatcher() {
    }

    /**
     * @param orders   os pedidos citados pela nota e os vinculados à mão; outros são ignorados
     * @param mappings código do fornecedor da nota para o código interno
     */
    public static Result match(InvoiceFacts invoice, List<OrderFacts> orders, Map<String, String> mappings,
            Decisions decisions) {
        Map<String, OrderFacts> byNumber = new LinkedHashMap<>();
        orders.stream()
                .filter(o -> o.companyId().equals(invoice.companyId()))
                .forEach(o -> byNumber.put(o.orderNumber(), o));

        Set<UUID> cited = new LinkedHashSet<>();
        cite(cited, byNumber.get(invoice.orderReference()), decisions);
        invoice.items().forEach(item -> cite(cited, byNumber.get(item.orderReference()), decisions));

        List<OrderFacts> linked = orders.stream()
                .filter(o -> cited.contains(o.id()) || decisions.linkedOrders().contains(o.id()))
                .toList();

        List<ItemMatch> items = new ArrayList<>();
        for (InvoiceItemFacts item : invoice.items()) {
            if (!decisions.manualItems().contains(item.id())) {
                matchItem(invoice, item, byNumber, linked, mappings, decisions, items);
            }
        }
        return new Result(cited, items);
    }

    private static void cite(Set<UUID> cited, OrderFacts order, Decisions decisions) {
        if (order != null && !decisions.rejectedOrders().contains(order.id())) {
            cited.add(order.id());
        }
    }

    private static void matchItem(InvoiceFacts invoice, InvoiceItemFacts item, Map<String, OrderFacts> byNumber,
            List<OrderFacts> linked, Map<String, String> mappings, Decisions decisions, List<ItemMatch> items) {
        String reference = item.orderReference() != null ? item.orderReference() : invoice.orderReference();
        OrderFacts informed = byNumber.get(reference);
        if (informed != null && decisions.rejectedOrders().contains(informed.id())) {
            informed = null;
        }
        // quem cita um pedido que existe só se vincula a ele
        List<OrderItemFacts> candidates = (informed != null ? List.of(informed) : linked).stream()
                .flatMap(o -> o.items().stream())
                .filter(line -> !decisions.rejectedPairs().contains(new Pair(item.id(), line.id())))
                .toList();

        if (informed != null && item.orderLineReference() != null) {
            OrderItemFacts line = candidates.stream()
                    .filter(c -> c.lineNumber() == item.orderLineReference())
                    .findFirst().orElse(null);
            if (line != null) {
                items.add(new ItemMatch(item.id(), line.id(), MatchMethod.ORDER_REFERENCE));
                return;
            }
        }
        if (item.gtin() != null && only(item, candidates, c -> item.gtin().equals(c.gtin()), MatchMethod.GTIN, items)) {
            return;
        }
        String internalCode = mappings.get(item.supplierCode());
        if (internalCode != null) {
            only(item, candidates, c -> internalCode.equals(c.itemCode()), MatchMethod.SUPPLIER_CODE, items);
        }
    }

    /**
     * Vincula se houver exatamente um candidato.
     *
     * @return se este critério decidiu, vinculando ou deixando sem vínculo por haver mais de um
     */
    private static boolean only(InvoiceItemFacts item, List<OrderItemFacts> candidates,
            Predicate<OrderItemFacts> criterion, MatchMethod method, List<ItemMatch> items) {
        List<OrderItemFacts> found = candidates.stream().filter(criterion).limit(2).toList();
        if (found.size() == 1) {
            items.add(new ItemMatch(item.id(), found.getFirst().id(), method));
        }
        return !found.isEmpty();
    }
}
