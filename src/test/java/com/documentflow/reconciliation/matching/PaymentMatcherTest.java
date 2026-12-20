package com.documentflow.reconciliation.matching;

import static org.assertj.core.api.Assertions.assertThat;

import com.documentflow.records.RecordsLookup.InvoiceFacts;
import com.documentflow.records.RecordsLookup.PaymentFacts;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PaymentMatcherTest {

    private static final UUID COMPANY = UUID.randomUUID();
    private static final UUID SUPPLIER = UUID.randomUUID();

    @Test
    void theAccessKeyComesBeforeTheNumber() {
        InvoiceFacts byKey = invoice(COMPANY, SUPPLIER, "KEY-A", 10, true);
        InvoiceFacts byNumber = invoice(COMPANY, SUPPLIER, "KEY-B", 20, true);

        assertThat(match(payment("KEY-A", 20), byKey, byNumber))
                .contains(new PaymentMatcher.Match(byKey.id(), MatchMethod.ACCESS_KEY));
    }

    /** A chave diz qual é a nota: sem ela no sistema, o número não serve de substituto. */
    @Test
    void aKeyThatIsNotHereDoesNotFallBackToTheNumber() {
        assertThat(match(payment("KEY-X", 10), invoice(COMPANY, SUPPLIER, "KEY-A", 10, true))).isEmpty();
    }

    @Test
    void anInvoiceOfAnotherCompanyIsNotPaidByThisOne() {
        assertThat(match(payment("KEY-A", null), invoice(UUID.randomUUID(), SUPPLIER, "KEY-A", 10, true))).isEmpty();
    }

    @Test
    void theNumberWorksOnlyWithTheSupplier() {
        InvoiceFacts invoice = invoice(COMPANY, SUPPLIER, "KEY-A", 10, true);

        assertThat(match(payment(null, 10), invoice))
                .contains(new PaymentMatcher.Match(invoice.id(), MatchMethod.INVOICE_NUMBER));
        assertThat(match(payment(null, 10), invoice(COMPANY, UUID.randomUUID(), "KEY-B", 10, true))).isEmpty();
        assertThat(match(payment(null, 11), invoice)).isEmpty();
        assertThat(match(payment(null, null), invoice)).isEmpty();
    }

    @Test
    void twoSeriesWithTheSameNumberMeanNoLink() {
        assertThat(match(payment(null, 10), invoice(COMPANY, SUPPLIER, "KEY-A", 10, true),
                invoice(COMPANY, SUPPLIER, "KEY-B", 10, true))).isEmpty();
    }

    @Test
    void betweenACancelledInvoiceAndAnActiveOneTheActiveIsChosen() {
        InvoiceFacts active = invoice(COMPANY, SUPPLIER, "KEY-B", 10, true);

        assertThat(match(payment(null, 10), invoice(COMPANY, SUPPLIER, "KEY-A", 10, false), active))
                .contains(new PaymentMatcher.Match(active.id(), MatchMethod.INVOICE_NUMBER));
    }

    /** Pagar uma nota cancelada é o que a conferência precisa enxergar. */
    @Test
    void aCancelledInvoiceAloneIsStillLinked() {
        InvoiceFacts cancelled = invoice(COMPANY, SUPPLIER, "KEY-A", 10, false);

        assertThat(match(payment(null, 10), cancelled))
                .contains(new PaymentMatcher.Match(cancelled.id(), MatchMethod.INVOICE_NUMBER));
    }

    @Test
    void aRejectedPairIsNotLinkedAgain() {
        InvoiceFacts invoice = invoice(COMPANY, SUPPLIER, "KEY-A", 10, true);

        assertThat(PaymentMatcher.match(payment("KEY-A", 10), List.of(invoice), Set.of(invoice.id()))).isEmpty();
    }

    private static Optional<PaymentMatcher.Match> match(PaymentFacts payment, InvoiceFacts... invoices) {
        return PaymentMatcher.match(payment, List.of(invoices), Set.of());
    }

    private static PaymentFacts payment(String accessKey, Integer number) {
        return new PaymentFacts(UUID.randomUUID(), COMPANY, SUPPLIER, new BigDecimal("10.00"), accessKey, number);
    }

    private static InvoiceFacts invoice(UUID company, UUID supplier, String key, int number, boolean active) {
        return new InvoiceFacts(UUID.randomUUID(), company, supplier, key, number, active, null, List.of());
    }
}
