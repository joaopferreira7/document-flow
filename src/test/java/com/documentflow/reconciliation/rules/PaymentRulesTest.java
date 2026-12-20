package com.documentflow.reconciliation.rules;

import static com.documentflow.reconciliation.rules.Parameter.AMOUNT;
import static com.documentflow.reconciliation.rules.RuleCode.CANCELLED_INVOICE_PAID;
import static com.documentflow.reconciliation.rules.RuleCode.INSTALLMENT_UNPAID;
import static com.documentflow.reconciliation.rules.RuleCode.PAYMENT_AMOUNT_MISMATCH;
import static com.documentflow.reconciliation.rules.RuleCode.PAYMENT_DUPLICATE;
import static com.documentflow.reconciliation.rules.RuleCode.PAYMENT_WITHOUT_INVOICE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import com.documentflow.records.RecordsSnapshot.Invoice;
import com.documentflow.records.RecordsSnapshot.Payment;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Pagamentos: duplicados, a mais, a menos, sem nota, de nota cancelada e parcelas vencidas. */
class PaymentRulesTest {

    private final World world = new World();

    private Invoice invoice(String price) {
        return world.invoice().item("UN", "1", price).add();
    }

    @Test
    void twoPaymentsOfTheSameAmountAndDayOfTheSameInvoiceAreDuplicates() {
        Invoice invoice = invoice("200");
        Payment first = world.payment("PAG-1", "100.00", "2026-10-10");
        Payment second = world.payment("PAG-2", "100.00", "2026-10-10");
        world.pay(first, invoice);
        world.pay(second, invoice);

        assertThat(world.find(PAYMENT_DUPLICATE))
                .extracting(FindingCandidate::invoiceId, FindingCandidate::paymentId, FindingCandidate::actual,
                        FindingCandidate::severity)
                .containsExactly(tuple(invoice.id(), first.id(), "2", Severity.CRITICAL));
    }

    @Test
    void paymentsOfDifferentInvoicesDaysAmountsOrCompaniesAreNotDuplicates() {
        Invoice first = invoice("100");
        Invoice second = invoice("100");
        world.pay(world.payment("PAG-1", "100.00", "2026-10-10"), first);
        world.pay(world.payment("PAG-2", "100.00", "2026-10-10"), second);
        world.payment("PAG-3", "50.00", "2026-10-10");
        world.payment("PAG-4", "50.00", "2026-10-11");
        world.payment("PAG-5", "60.00", "2026-10-10");
        world.payment(world.otherCompany, world.supplier, "PAG-6", "60.00", "2026-10-10", null);
        world.payment(world.company, world.otherSupplier, "PAG-7", "60.00", "2026-10-10", null);
        // sem nota no sistema, mas citando notas diferentes
        world.payment(world.company, world.supplier, "PAG-8", "70.00", "2026-10-10", 1);
        world.payment(world.company, world.supplier, "PAG-9", "70.00", "2026-10-10", 2);

        assertThat(world.find(PAYMENT_DUPLICATE)).isEmpty();
    }

    @Test
    void twoPaymentsWithoutAnInvoiceAreDuplicatesToo() {
        world.payment("PAG-1", "100.00", "2026-10-10");
        world.payment("PAG-2", "100.00", "2026-10-10");

        assertThat(world.find(PAYMENT_DUPLICATE))
                .extracting(FindingCandidate::invoiceId, FindingCandidate::actual)
                .containsExactly(tuple(null, "2"));
    }

    @Test
    void payingAboveTheInvoiceIsCritical() {
        Invoice invoice = invoice("100");
        world.pay(world.payment("PAG-1", "100.01", "2026-10-10"), invoice);

        assertThat(world.find(PAYMENT_AMOUNT_MISMATCH))
                .extracting(FindingCandidate::invoiceId, FindingCandidate::severity, FindingCandidate::expected,
                        FindingCandidate::actual)
                .containsExactly(tuple(invoice.id(), Severity.CRITICAL, "100.00", "100.01"));
        assertThat(world.find(PAYMENT_AMOUNT_MISMATCH,
                new RuleSettings(true, Severity.CRITICAL, Map.of(AMOUNT, new BigDecimal("0.01"))))).isEmpty();
    }

    @Test
    void anOverdueInstallmentPaidInPartIsMediumAndOneNotPaidAtAllIsAnother() {
        Invoice invoice = world.invoice().item("UN", "1", "100")
                .installment("2026-10-01", "60.00").installment("2026-11-01", "40.00").add();
        world.pay(world.payment("PAG-1", "50.00", "2026-10-01"), invoice);

        assertThat(world.find(PAYMENT_AMOUNT_MISMATCH))
                .extracting(FindingCandidate::severity, FindingCandidate::expected, FindingCandidate::actual)
                .containsExactly(tuple(Severity.MEDIUM, "60.00", "50.00"));
        assertThat(world.find(INSTALLMENT_UNPAID))
                .extracting(FindingCandidate::invoiceId, FindingCandidate::expected)
                .containsExactly(tuple(invoice.id(), "40.00"));
    }

    @Test
    void anInstallmentNotYetDueIsNotReported() {
        Invoice invoice = world.invoice().item("UN", "1", "100")
                .installment("2026-10-01", "60.00").installment("2026-12-01", "40.00").add();
        world.pay(world.payment("PAG-1", "60.00", "2026-10-01"), invoice);
        world.invoice().item("UN", "1", "5").installment(null, "5.00").add();

        assertThat(world.find(PAYMENT_AMOUNT_MISMATCH)).isEmpty();
        assertThat(world.find(INSTALLMENT_UNPAID)).isEmpty();
    }

    /** Juros de parcelamento: a soma das duplicatas passa do valor da nota e pagar todas é certo. */
    @Test
    void payingInstallmentsThatAddUpToMoreThanTheInvoiceIsNotPayingTooMuch() {
        Invoice invoice = world.invoice().total("100").item("UN", "1", "100")
                .installment("2026-10-01", "52.00").installment("2026-11-01", "52.00").add();
        world.pay(world.payment("PAG-1", "52.00", "2026-10-01"), invoice);
        world.pay(world.payment("PAG-2", "52.00", "2026-11-01"), invoice);

        assertThat(world.find(PAYMENT_AMOUNT_MISMATCH)).isEmpty();
    }

    /** Sem duplicata, o que falta pagar vence na emissão. Sem pagamento nenhum, não há o que comparar. */
    @Test
    void anInvoiceWithoutInstallmentsPaidInPartIsReported() {
        Invoice partly = invoice("100");
        invoice("100");
        world.pay(world.payment("PAG-1", "99.00", "2026-10-10"), partly);

        assertThat(world.find(PAYMENT_AMOUNT_MISMATCH))
                .extracting(FindingCandidate::invoiceId, FindingCandidate::severity, FindingCandidate::actual)
                .containsExactly(tuple(partly.id(), Severity.MEDIUM, "99.00"));
    }

    /** Um CSV novo reduziu o pagamento depois de o usuário alocar mais do que isso. */
    @Test
    void anAllocationBeyondThePaymentIsCritical() {
        Invoice invoice = invoice("100");
        Payment payment = world.payment("PAG-1", "40.00", "2026-10-10");
        world.pay(payment, invoice, "100.00");

        assertThat(world.find(PAYMENT_AMOUNT_MISMATCH))
                .extracting(FindingCandidate::paymentId, FindingCandidate::severity, FindingCandidate::expected,
                        FindingCandidate::actual)
                .containsExactlyInAnyOrder(
                        tuple(payment.id(), Severity.CRITICAL, "40.00", "100.00"),
                        // e a nota só recebeu os 40,00
                        tuple(null, Severity.MEDIUM, "100.00", "40.00"));
    }

    @Test
    void aPaymentWithoutAnInvoiceIsReported() {
        Payment alone = world.payment("PAG-1", "10.00", "2026-10-10");
        world.pay(world.payment("PAG-2", "20.00", "2026-10-10"), invoice("20"));

        assertThat(world.find(PAYMENT_WITHOUT_INVOICE))
                .extracting(FindingCandidate::paymentId, FindingCandidate::actual)
                .containsExactly(tuple(alone.id(), "10.00"));
    }

    @Test
    void aCancelledInvoiceThatWasPaidIsCriticalAndIsNotChargedAnyFurther() {
        Invoice paid = world.invoice().cancelled().item("UN", "1", "100").installment("2026-10-01", "100").add();
        world.invoice().cancelled().item("UN", "1", "100").installment("2026-10-01", "100").add();
        world.pay(world.payment("PAG-1", "10.00", "2026-10-10"), paid);

        assertThat(world.find(CANCELLED_INVOICE_PAID))
                .extracting(FindingCandidate::invoiceId, FindingCandidate::actual)
                .containsExactly(tuple(paid.id(), "10.00"));
        assertThat(world.find(PAYMENT_AMOUNT_MISMATCH)).isEmpty();
        assertThat(world.find(INSTALLMENT_UNPAID)).isEmpty();
    }
}
