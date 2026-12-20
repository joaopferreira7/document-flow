package com.documentflow.reconciliation.matching;

import static org.assertj.core.api.Assertions.assertThat;

import com.documentflow.records.RecordsLookup.InvoiceFacts;
import com.documentflow.records.RecordsLookup.InvoiceItemFacts;
import com.documentflow.records.RecordsLookup.OrderFacts;
import com.documentflow.records.RecordsLookup.OrderItemFacts;
import com.documentflow.reconciliation.matching.InvoiceMatcher.Decisions;
import com.documentflow.reconciliation.matching.InvoiceMatcher.ItemMatch;
import com.documentflow.reconciliation.matching.InvoiceMatcher.Result;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ItemMatcherTest {

    private static final UUID COMPANY = UUID.randomUUID();
    private static final String GTIN = "7890000000017";

    private final OrderItemFacts screw = orderItem(1, "INT-1", GTIN);
    private final OrderItemFacts washer = orderItem(2, "INT-2", null);
    private final OrderFacts order = order("PC-1", screw, washer);

    @Test
    void theOrderAndLineInformedByTheSupplierComeFirst() {
        // o GTIN aponta para a linha 1; o fornecedor diz que é a linha 2
        InvoiceItemFacts item = item("P-9", GTIN, "PC-1", 2);

        Result result = match(invoice(null, item), Map.of(), Decisions.none(), order);

        assertThat(result.orderIds()).containsExactly(order.id());
        assertThat(result.items()).containsExactly(new ItemMatch(item.id(), washer.id(), MatchMethod.ORDER_REFERENCE));
    }

    @Test
    void theOrderOfTheWholeInvoiceServesItemsThatDoNotRepeatIt() {
        InvoiceItemFacts item = item("P-9", null, null, 2);

        Result result = match(invoice("PC-1", item), Map.of(), Decisions.none(), order);

        assertThat(result.items()).containsExactly(new ItemMatch(item.id(), washer.id(), MatchMethod.ORDER_REFERENCE));
    }

    @Test
    void withoutALineTheGtinIsUsedInsideTheCitedOrder() {
        InvoiceItemFacts item = item("P-9", GTIN, "PC-1", null);
        OrderFacts other = order("PC-2", orderItem(1, "X", GTIN));

        Result result = match(invoice(null, item), Map.of(), Decisions.none(), order, other);

        assertThat(result.items()).containsExactly(new ItemMatch(item.id(), screw.id(), MatchMethod.GTIN));
        assertThat(result.orderIds()).containsExactly(order.id());
    }

    @Test
    void aLineThatDoesNotExistFallsBackToTheGtin() {
        InvoiceItemFacts item = item("P-9", GTIN, "PC-1", 40);

        assertThat(match(invoice(null, item), Map.of(), Decisions.none(), order).items())
                .containsExactly(new ItemMatch(item.id(), screw.id(), MatchMethod.GTIN));
    }

    @Test
    void theSupplierCodeMappingIsTheLastResort() {
        InvoiceItemFacts item = item("P-9", null, "PC-1", null);

        assertThat(match(invoice(null, item), Map.of("P-9", "INT-2"), Decisions.none(), order).items())
                .containsExactly(new ItemMatch(item.id(), washer.id(), MatchMethod.SUPPLIER_CODE));
        assertThat(match(invoice(null, item), Map.of(), Decisions.none(), order).items()).isEmpty();
    }

    /** O código do fornecedor não é o código interno: só o de-para liga um ao outro. */
    @Test
    void aSupplierCodeEqualToAnInternalCodeIsNotAMatch() {
        InvoiceItemFacts item = item("INT-2", null, "PC-1", null);

        assertThat(match(invoice(null, item), Map.of(), Decisions.none(), order).items()).isEmpty();
    }

    @Test
    void twoCandidatesMeanNoLink() {
        OrderFacts twice = order("PC-1", orderItem(1, "A", GTIN), orderItem(2, "B", GTIN), orderItem(3, "C", null),
                orderItem(4, "C", null));
        InvoiceItemFacts byGtin = item("P-1", GTIN, "PC-1", null);
        InvoiceItemFacts byCode = item("P-2", null, "PC-1", null);

        assertThat(match(invoice(null, byGtin, byCode), Map.of("P-1", "A", "P-2", "C"), Decisions.none(), twice)
                .items()).isEmpty();
    }

    @Test
    void anInvoiceWithoutAnyReferenceWaitsForSomeoneToPickTheOrder() {
        InvoiceItemFacts item = item("P-9", GTIN, null, null);

        Result alone = match(invoice(null, item), Map.of(), Decisions.none(), order);
        assertThat(alone.orderIds()).isEmpty();
        assertThat(alone.items()).isEmpty();

        Decisions picked = new Decisions(Set.of(order.id()), Set.of(), Set.of(), Set.of());
        assertThat(match(invoice(null, item), Map.of(), picked, order).items())
                .containsExactly(new ItemMatch(item.id(), screw.id(), MatchMethod.GTIN));
    }

    @Test
    void aWrongReferenceUsesTheOrderPickedByHand() {
        InvoiceItemFacts item = item("P-9", GTIN, "PC-ERRADO", 1);
        Decisions picked = new Decisions(Set.of(order.id()), Set.of(), Set.of(), Set.of());

        assertThat(match(invoice(null, item), Map.of(), picked, order).items())
                .containsExactly(new ItemMatch(item.id(), screw.id(), MatchMethod.GTIN));
    }

    @Test
    void anItemCitingAnOrderDoesNotBorrowFromAnotherOne() {
        InvoiceItemFacts item = item("P-9", GTIN, "PC-2", null);
        OrderFacts empty = order("PC-2", orderItem(1, "X", null));
        Decisions picked = new Decisions(Set.of(order.id()), Set.of(), Set.of(), Set.of());

        assertThat(match(invoice(null, item), Map.of(), picked, order, empty).items()).isEmpty();
    }

    @Test
    void anOrderUnlinkedByTheUserIsNotLinkedAgain() {
        InvoiceItemFacts item = item("P-9", GTIN, "PC-1", 1);
        Decisions rejected = new Decisions(Set.of(), Set.of(order.id()), Set.of(), Set.of());

        Result result = match(invoice("PC-1", item), Map.of(), rejected, order);

        assertThat(result.orderIds()).isEmpty();
        assertThat(result.items()).isEmpty();
    }

    @Test
    void anItemLinkedByHandIsLeftAlone() {
        InvoiceItemFacts item = item("P-9", GTIN, "PC-1", 1);
        Decisions manual = new Decisions(Set.of(), Set.of(), Set.of(item.id()), Set.of());

        assertThat(match(invoice(null, item), Map.of(), manual, order).items()).isEmpty();
    }

    @Test
    void aRejectedPairIsSkippedAndTheNextStepStillCounts() {
        InvoiceItemFacts item = item("P-9", GTIN, "PC-1", 2);
        Decisions rejected = new Decisions(Set.of(), Set.of(), Set.of(),
                Set.of(new InvoiceMatcher.Pair(item.id(), washer.id())));

        assertThat(match(invoice(null, item), Map.of(), rejected, order).items())
                .containsExactly(new ItemMatch(item.id(), screw.id(), MatchMethod.GTIN));
    }

    @Test
    void twoItemsMayDeliverTheSameOrderLine() {
        InvoiceItemFacts first = item("P-9", GTIN, "PC-1", null);
        InvoiceItemFacts second = item("P-9", GTIN, "PC-1", null);

        assertThat(match(invoice(null, first, second), Map.of(), Decisions.none(), order).items())
                .extracting(ItemMatch::orderItemId).containsExactly(screw.id(), screw.id());
    }

    /** Um pedido de outra empresa com o mesmo número não é o pedido desta nota. */
    @Test
    void theOrderNumberIsSearchedInTheCompanyOfTheInvoice() {
        OrderFacts elsewhere = new OrderFacts(UUID.randomUUID(), UUID.randomUUID(), "PC-1", List.of(screw));

        Result result = match(invoice("PC-1", item("P-9", GTIN, null, 1)), Map.of(), Decisions.none(), elsewhere);

        assertThat(result.orderIds()).isEmpty();
        assertThat(result.items()).isEmpty();
    }

    private static Result match(InvoiceFacts invoice, Map<String, String> mappings, Decisions decisions,
            OrderFacts... orders) {
        return InvoiceMatcher.match(invoice, List.of(orders), mappings, decisions);
    }

    private static InvoiceFacts invoice(String orderReference, InvoiceItemFacts... items) {
        return new InvoiceFacts(UUID.randomUUID(), COMPANY, UUID.randomUUID(), "key", 1, true, orderReference,
                List.of(items));
    }

    private static InvoiceItemFacts item(String code, String gtin, String order, Integer line) {
        return new InvoiceItemFacts(UUID.randomUUID(), 1, code, gtin, order, line);
    }

    private static OrderFacts order(String number, OrderItemFacts... items) {
        return new OrderFacts(UUID.randomUUID(), COMPANY, number, List.of(items));
    }

    private static OrderItemFacts orderItem(int line, String code, String gtin) {
        return new OrderItemFacts(UUID.randomUUID(), line, code, gtin);
    }
}
