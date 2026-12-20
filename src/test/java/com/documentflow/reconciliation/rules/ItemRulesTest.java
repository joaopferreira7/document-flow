package com.documentflow.reconciliation.rules;

import static com.documentflow.reconciliation.rules.Parameter.AMOUNT;
import static com.documentflow.reconciliation.rules.Parameter.PERCENT;
import static com.documentflow.reconciliation.rules.RuleCode.ITEM_NOT_IN_ORDER;
import static com.documentflow.reconciliation.rules.RuleCode.ORDER_TOTAL_EXCEEDED;
import static com.documentflow.reconciliation.rules.RuleCode.QUANTITY_EXCEEDED;
import static com.documentflow.reconciliation.rules.RuleCode.UNIT_MISMATCH;
import static com.documentflow.reconciliation.rules.RuleCode.UNIT_PRICE_MISMATCH;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import com.documentflow.records.RecordsSnapshot.Invoice;
import com.documentflow.records.RecordsSnapshot.Order;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Preço, quantidade, unidade, total do pedido e item que o pedido não tem. */
class ItemRulesTest {

    private final World world = new World();

    private static RuleSettings tolerance(Parameter parameter, String value) {
        return new RuleSettings(true, Severity.HIGH, Map.of(parameter, new BigDecimal(value)));
    }

    /** Uma nota de um item só ligada a um pedido de um item só. */
    private Invoice pair(String orderPrice, String invoicePrice) {
        Order order = world.order("PC-" + orderPrice + "-" + invoicePrice).item("UN", "10", orderPrice).add();
        Invoice invoice = world.invoice().item("UN", "10", invoicePrice).add();
        world.link(invoice, order);
        world.link(invoice, 0, order, 0);
        return invoice;
    }

    @Test
    void aUnitPriceAboveOrBelowTheOrderIsReported() {
        pair("5.50", "5.50");
        Invoice above = pair("5.50", "5.60");
        Invoice below = pair("5.50", "5.40");

        assertThat(world.find(UNIT_PRICE_MISMATCH))
                .extracting(FindingCandidate::invoiceId, FindingCandidate::expected, FindingCandidate::actual)
                .containsExactly(tuple(above.id(), "5.50", "5.60"), tuple(below.id(), "5.50", "5.40"));
    }

    @Test
    void theToleranceInMoneyOrInPercentAcceptsSmallDifferences() {
        pair("100.00", "101.00");

        assertThat(world.find(UNIT_PRICE_MISMATCH, tolerance(PERCENT, "1"))).isEmpty();
        assertThat(world.find(UNIT_PRICE_MISMATCH, tolerance(AMOUNT, "1"))).isEmpty();
        assertThat(world.find(UNIT_PRICE_MISMATCH, tolerance(PERCENT, "0.99"))).hasSize(1);
        assertThat(world.find(UNIT_PRICE_MISMATCH, tolerance(AMOUNT, "0.99"))).hasSize(1);
    }

    /** O pedido traz o preço combinado; a nota pode chegar a ele com desconto no item (vDesc). */
    @Test
    void theItemDiscountCountsInThePriceAndInTheOrderTotal() {
        Order order = world.order("PC-1").item("UN", "10", "9.00").add();
        Invoice invoice = world.invoice().item("UN", "10", "10.00", "10.00", true, null).add();
        world.link(invoice, order);
        world.link(invoice, 0, order, 0);

        assertThat(world.find(UNIT_PRICE_MISMATCH)).isEmpty();
        assertThat(world.find(ORDER_TOTAL_EXCEEDED)).isEmpty();
    }

    /** 29,00 por 3 unidades não tem preço unitário exato: a diferença de um centavo na linha é arredondamento. */
    @Test
    void aCentOfRoundingInADiscountedLineIsNotAPriceDifference() {
        Order order = world.order("PC-1").item("UN", "3", "9.67").add();
        Invoice invoice = world.invoice().item("UN", "3", "10.00", "1.00", true, null).add();
        world.link(invoice, order);
        world.link(invoice, 0, order, 0);

        assertThat(world.find(UNIT_PRICE_MISMATCH)).isEmpty();
    }

    /** A nota arredonda o preço unitário em menos casas que o pedido, e a linha dá o mesmo dinheiro. */
    @Test
    void aLineThatCostsWhatTheOrderPriceGivesIsNotAPriceDifference() {
        pair("0.3333333333", "0.3333");

        assertThat(world.find(UNIT_PRICE_MISMATCH)).isEmpty();
    }

    @Test
    void quantityAccumulatesOverTheInvoicesOfTheSameOrderItem() {
        Order order = world.order("PC-1").item("UN", "10", "5").add();
        Invoice first = world.invoice().item("UN", "6", "5").add();
        Invoice second = world.invoice().item("UN", "5", "5").add();
        Invoice cancelled = world.invoice().cancelled().item("UN", "100", "5").add();
        for (Invoice invoice : new Invoice[] {first, second, cancelled}) {
            world.link(invoice, order);
            world.link(invoice, 0, order, 0);
        }

        assertThat(world.find(QUANTITY_EXCEEDED))
                .extracting(FindingCandidate::purchaseOrderId, FindingCandidate::expected, FindingCandidate::actual)
                .containsExactly(tuple(order.id(), "10", "11"));
        assertThat(world.find(QUANTITY_EXCEEDED, tolerance(PERCENT, "10"))).isEmpty();
    }

    @Test
    void aDifferentUnitIsReportedAndNeitherQuantityNorPriceIsCompared() {
        Order order = world.order("PC-1").item("CX", "1", "100").add();
        Invoice invoice = world.invoice().item("UN", "100", "1").add();
        world.link(invoice, order);
        world.link(invoice, 0, order, 0);

        assertThat(world.find(UNIT_MISMATCH))
                .extracting(FindingCandidate::invoiceId, FindingCandidate::expected, FindingCandidate::actual)
                .containsExactly(tuple(invoice.id(), "CX", "UN"));
        assertThat(world.find(QUANTITY_EXCEEDED)).isEmpty();
        assertThat(world.find(UNIT_PRICE_MISMATCH)).isEmpty();
    }

    /** Frete e impostos ficam de fora: o que se compara são os produtos, menos o desconto. */
    @Test
    void theProductsOfTheInvoicesCannotExceedTheOrderTotal() {
        Order order = world.order("PC-1").item("UN", "10", "10").add();
        Invoice first = world.invoice().total("75.00").item("UN", "6", "10").add();
        Invoice second = world.invoice().item("UN", "4", "10").item("UN", "1", "20").add();
        for (Invoice invoice : new Invoice[] {first, second}) {
            world.link(invoice, order);
            world.link(invoice, 0, order, 0);
        }

        assertThat(world.find(ORDER_TOTAL_EXCEEDED))
                .extracting(FindingCandidate::purchaseOrderId, FindingCandidate::expected, FindingCandidate::actual)
                .containsExactly(tuple(order.id(), "100.00", "120.00"));
        assertThat(world.find(ORDER_TOTAL_EXCEEDED, tolerance(AMOUNT, "20"))).isEmpty();
    }

    /** Uma nota de dois pedidos entra em cada um só com os itens daquele pedido. */
    @Test
    void anInvoiceOfTwoOrdersIsSplitByItsItems() {
        Order first = world.order("PC-1").item("UN", "1", "10").add();
        Order second = world.order("PC-2").item("UN", "1", "20").add();
        Invoice invoice = world.invoice().item("UN", "1", "10").item("UN", "1", "20").item("UN", "1", "99").add();
        world.link(invoice, first);
        world.link(invoice, second);
        world.link(invoice, 0, first, 0);
        world.link(invoice, 1, second, 0);

        assertThat(world.find(ORDER_TOTAL_EXCEEDED)).isEmpty();
    }

    @Test
    void aFreeSampleDoesNotCountAgainstTheOrder() {
        Order order = world.order("PC-1").item("UN", "1", "10").add();
        Invoice invoice = world.invoice().item("UN", "1", "10").item("UN", "1", "10", "0", false, null).add();
        world.link(invoice, order);
        world.link(invoice, 0, order, 0);

        assertThat(world.find(ORDER_TOTAL_EXCEEDED)).isEmpty();
        assertThat(world.find(ITEM_NOT_IN_ORDER)).isEmpty();
    }

    @Test
    void anItemWithoutACounterpartIsReportedOnlyWhenTheInvoiceHasAnOrder() {
        Order order = world.order("PC-1").item("UN", "1", "10").add();
        Invoice linked = world.invoice().item("UN", "1", "10").item("UN", "1", "20").add();
        world.link(linked, order);
        world.link(linked, 0, order, 0);
        world.invoice().item("UN", "1", "10").add();

        assertThat(world.find(ITEM_NOT_IN_ORDER))
                .extracting(FindingCandidate::invoiceId, FindingCandidate::keys)
                .containsExactly(tuple(linked.id(), java.util.List.of(linked.items().get(1).id().toString())));
    }
}
