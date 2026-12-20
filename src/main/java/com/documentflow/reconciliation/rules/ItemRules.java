package com.documentflow.reconciliation.rules;

import static com.documentflow.reconciliation.rules.AbstractRule.rule;
import static com.documentflow.reconciliation.rules.AbstractRule.simple;

import com.documentflow.records.RecordsSnapshot.Invoice;
import com.documentflow.records.RecordsSnapshot.InvoiceItem;
import com.documentflow.records.RecordsSnapshot.Order;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Preço, quantidade, unidade, total do pedido e item que o pedido não tem. Brinde e serviço (fora do
 * total de produtos da nota) não entram nas comparações, e item em outra unidade não tem quantidade nem
 * preço comparáveis.
 */
final class ItemRules {

    /** Arredondamento que uma linha da nota pode ter: um centavo. */
    private static final BigDecimal CENT = new BigDecimal("0.01");

    private ItemRules() {
    }

    static List<ValidationRule> all() {
        return List.of(
                rule(RuleCode.UNIT_PRICE_MISMATCH, ItemRules::unitPrice),
                rule(RuleCode.ORDER_TOTAL_EXCEEDED, ItemRules::orderTotal),
                rule(RuleCode.QUANTITY_EXCEEDED, ItemRules::quantity),
                simple(RuleCode.ITEM_NOT_IN_ORDER, ItemRules::notInOrder),
                simple(RuleCode.UNIT_MISMATCH, ItemRules::unitMismatch));
    }

    /** Os itens de nota ligados a um item de pedido. */
    private static void forEachLinked(ReconciliationContext context,
            BiConsumer<Invoice, Linked> action) {
        for (Invoice invoice : context.activeInvoices()) {
            for (InvoiceItem item : invoice.items()) {
                ReconciliationContext.OrderLine line = context.orderLineOf(item);
                if (line != null && item.inProductsTotal()) {
                    action.accept(invoice, new Linked(item, line));
                }
            }
        }
    }

    private record Linked(InvoiceItem item, ReconciliationContext.OrderLine line) {

        boolean sameUnit() {
            return item.unit().equals(line.item().unit());
        }
    }

    private static void unitPrice(ReconciliationContext context, RuleSettings settings, AbstractRule.Findings found) {
        forEachLinked(context, (invoice, linked) -> {
            InvoiceItem item = linked.item();
            BigDecimal ordered = linked.line().item().unitPrice();
            if (!linked.sameUnit() || item.quantity().signum() == 0) {
                return;
            }
            boolean discounted = item.discountAmount().signum() > 0;
            BigDecimal net = item.totalAmount().subtract(item.discountAmount());
            BigDecimal atOrderPrice = item.quantity().multiply(ordered).setScale(2, RoundingMode.HALF_UP);
            // o mesmo dinheiro não é diferença de preço; com desconto, o rateio pode arredondar um centavo
            if (net.subtract(atOrderPrice).abs().compareTo(discounted ? CENT : BigDecimal.ZERO) <= 0) {
                return;
            }
            BigDecimal charged = discounted
                    ? net.divide(item.quantity(), 10, RoundingMode.HALF_UP)
                    : item.unitPrice();
            if (settings.tolerates(charged.subtract(ordered), ordered)) {
                return;
            }
            found.add().keys(item.id(), linked.line().item().id()).about(invoice).about(linked.line().order())
                    .detail("orderNumber", linked.line().order().orderNumber())
                    .detail("invoiceLine", item.lineNumber())
                    .detail("orderLine", linked.line().item().lineNumber())
                    .values(Format.price(ordered), Format.price(charged));
        });
    }

    private static void orderTotal(ReconciliationContext context, RuleSettings settings, AbstractRule.Findings found) {
        Map<Order, BigDecimal> billed = new LinkedHashMap<>();
        Map<Order, Integer> lines = new HashMap<>();
        for (Invoice invoice : context.activeInvoices()) {
            List<ReconciliationContext.OrderLink> links = context.orderLinksOf(invoice.id());
            for (InvoiceItem item : invoice.items()) {
                ReconciliationContext.OrderLine line = context.orderLineOf(item);
                Order order = line != null ? line.order()
                        // nota de um pedido só: o que não tem item correspondente também é desse pedido
                        : links.size() == 1 ? context.order(links.getFirst().purchaseOrderId()) : null;
                if (order == null || !item.inProductsTotal()) {
                    continue;
                }
                billed.merge(order, item.totalAmount().subtract(item.discountAmount()), BigDecimal::add);
                lines.merge(order, 1, Integer::sum);
            }
        }
        context.orders().stream().filter(billed::containsKey).forEach(order -> {
            BigDecimal excess = billed.get(order).subtract(order.totalAmount());
            BigDecimal rounding = CENT.multiply(BigDecimal.valueOf(lines.get(order)));
            if (excess.compareTo(rounding) <= 0 || settings.tolerates(excess, order.totalAmount())) {
                return;
            }
            found.add().keys(order.id()).about(order)
                    .detail("orderNumber", order.orderNumber())
                    .values(Format.money(order.totalAmount()), Format.money(billed.get(order)));
        });
    }

    private static void quantity(ReconciliationContext context, RuleSettings settings, AbstractRule.Findings found) {
        Map<ReconciliationContext.OrderLine, BigDecimal> billed = new LinkedHashMap<>();
        forEachLinked(context, (invoice, linked) -> {
            if (linked.sameUnit()) {
                billed.merge(linked.line(), linked.item().quantity(), BigDecimal::add);
            }
        });
        billed.forEach((line, quantity) -> {
            BigDecimal ordered = line.item().quantity();
            BigDecimal excess = quantity.subtract(ordered);
            // só há folga percentual: quantidade não tem valor em reais
            BigDecimal allowed = ordered.multiply(settings.get(Parameter.PERCENT)).movePointLeft(2);
            if (excess.signum() <= 0 || excess.compareTo(allowed) <= 0) {
                return;
            }
            found.add().keys(line.item().id()).about(line.order())
                    .detail("orderNumber", line.order().orderNumber())
                    .detail("orderLine", line.item().lineNumber())
                    .values(Format.quantity(ordered), Format.quantity(quantity));
        });
    }

    /** Só para nota que tem pedido: a que não tem já é uma divergência por si. */
    private static void notInOrder(ReconciliationContext context, AbstractRule.Findings found) {
        for (Invoice invoice : context.activeInvoices()) {
            if (context.orderLinksOf(invoice.id()).isEmpty()) {
                continue;
            }
            for (InvoiceItem item : invoice.items()) {
                if (item.inProductsTotal() && context.orderLineOf(item) == null) {
                    found.add().keys(item.id()).about(invoice)
                            .detail("invoiceLine", item.lineNumber())
                            .values("item do pedido", "nenhum");
                }
            }
        }
    }

    private static void unitMismatch(ReconciliationContext context, AbstractRule.Findings found) {
        forEachLinked(context, (invoice, linked) -> {
            if (!linked.sameUnit()) {
                found.add().keys(linked.item().id(), linked.line().item().id())
                        .about(invoice).about(linked.line().order())
                        .detail("orderNumber", linked.line().order().orderNumber())
                        .detail("invoiceLine", linked.item().lineNumber())
                        .detail("orderLine", linked.line().item().lineNumber())
                        .values(linked.line().item().unit(), linked.item().unit());
            }
        });
    }
}
