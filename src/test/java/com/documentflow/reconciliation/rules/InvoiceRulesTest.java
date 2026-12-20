package com.documentflow.reconciliation.rules;

import static com.documentflow.reconciliation.rules.RuleCode.COMPANY_MISMATCH;
import static com.documentflow.reconciliation.rules.RuleCode.INVOICE_DUPLICATE_SUBMISSION;
import static com.documentflow.reconciliation.rules.RuleCode.INVOICE_NUMBER_REUSED;
import static com.documentflow.reconciliation.rules.RuleCode.INVOICE_WITHOUT_ORDER;
import static com.documentflow.reconciliation.rules.RuleCode.ORDER_NOT_INVOICED;
import static com.documentflow.reconciliation.rules.RuleCode.ORDER_REFERENCE_NOT_FOUND;
import static com.documentflow.reconciliation.rules.RuleCode.SUPPLIER_TAX_ID_MISMATCH;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import com.documentflow.records.RecordsSnapshot.Invoice;
import com.documentflow.records.RecordsSnapshot.Order;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Fornecedor, empresa, reenvios, número repetido e o que deveria existir e não existe. */
class InvoiceRulesTest {

    private final World world = new World();

    private Invoice invoiceOf(java.util.UUID supplier) {
        return world.invoice().supplier(supplier).item("UN", "1", "10").add();
    }

    @Test
    void anotherSupplierIsCriticalAndAnotherBranchOfTheSameOneIsLow() {
        Order order = world.order("PC-1").item("UN", "1", "10").add();
        Invoice same = invoiceOf(world.supplier);
        Invoice branch = invoiceOf(world.supplierBranch);
        Invoice other = invoiceOf(world.otherSupplier);
        world.link(same, order);
        world.link(branch, order);
        world.link(other, order);

        assertThat(world.find(SUPPLIER_TAX_ID_MISMATCH))
                .extracting(FindingCandidate::invoiceId, FindingCandidate::severity, FindingCandidate::expected,
                        FindingCandidate::actual)
                .containsExactly(tuple(branch.id(), Severity.LOW, "12345678000195", "12345678000276"),
                        tuple(other.id(), Severity.CRITICAL, "12345678000195", "99999999000191"));
    }

    /** A gravidade configurada vale para o caso principal; o caso leve continua leve. */
    @Test
    void theConfiguredSeverityAppliesToTheMainCaseOnly() {
        Order order = world.order("PC-1").item("UN", "1", "10").add();
        world.link(invoiceOf(world.supplierBranch), order);
        world.link(invoiceOf(world.otherSupplier), order);

        assertThat(world.find(SUPPLIER_TAX_ID_MISMATCH, new RuleSettings(true, Severity.MEDIUM, Map.of())))
                .extracting(FindingCandidate::severity)
                .containsExactly(Severity.LOW, Severity.MEDIUM);
    }

    @Test
    void anInvoiceForAnotherCompanyThanTheOrderOnlyHappensByHand() {
        Order order = world.order("PC-1").company(world.otherCompany).item("UN", "1", "10").add();
        Invoice invoice = invoiceOf(world.supplier);
        world.linkByHand(invoice, order);

        assertThat(world.find(COMPANY_MISMATCH))
                .extracting(FindingCandidate::invoiceId, FindingCandidate::purchaseOrderId,
                        FindingCandidate::expected, FindingCandidate::actual)
                .containsExactly(tuple(invoice.id(), order.id(), "11222333000262", "11222333000181"));
    }

    @Test
    void aCancelledInvoiceIsNotComparedWithItsOrder() {
        Order order = world.order("PC-1").company(world.otherCompany).item("UN", "1", "10").add();
        Invoice invoice = world.invoice().supplier(world.otherSupplier).cancelled().item("UN", "1", "10").add();
        world.linkByHand(invoice, order);

        assertThat(world.find(SUPPLIER_TAX_ID_MISMATCH)).isEmpty();
        assertThat(world.find(COMPANY_MISMATCH)).isEmpty();
    }

    @Test
    void eachResubmittedFileIsReportedCriticalIfTheContentDiffers() {
        Invoice invoice = world.invoice().item("UN", "1", "10")
                .resubmitted(false, "10.00").resubmitted(true, "12.00").add();

        assertThat(world.find(INVOICE_DUPLICATE_SUBMISSION))
                .extracting(FindingCandidate::documentId, FindingCandidate::severity, FindingCandidate::actual)
                .containsExactlyInAnyOrder(
                        tuple(invoice.resubmissions().get(0).documentId(), Severity.LOW, "10.00"),
                        tuple(invoice.resubmissions().get(1).documentId(), Severity.CRITICAL, "12.00"));
    }

    @Test
    void theSameNumberOfTheSameSupplierAndSeriesWithAnotherKeyIsReportedOnce() {
        world.invoice().number(7).item("UN", "1", "10").add();
        Invoice later = world.invoice().number(7).item("UN", "1", "10").add();
        world.invoice().number(7).series(2).item("UN", "1", "10").add();
        world.invoice().number(7).supplier(world.otherSupplier).item("UN", "1", "10").add();
        world.invoice().number(8).item("UN", "1", "10").add();
        world.invoice().number(8).cancelled().item("UN", "1", "10").add();

        assertThat(world.find(INVOICE_NUMBER_REUSED))
                .extracting(FindingCandidate::invoiceId, FindingCandidate::actual)
                .containsExactly(tuple(later.id(), "2"));
    }

    @Test
    void anOrderNumberThatDoesNotExistInTheCompanyIsReportedOncePerNumber() {
        world.order("PC-1").item("UN", "1", "10").add();
        world.order("PC-9").company(world.otherCompany).item("UN", "1", "10").add();
        Invoice invoice = world.invoice().cites("PC-1")
                .item("UN", "1", "10")
                .item("UN", "1", "10", "0", true, "PC-9")
                .item("UN", "1", "10", "0", true, "PC-9")
                .add();

        assertThat(world.find(ORDER_REFERENCE_NOT_FOUND))
                .extracting(FindingCandidate::invoiceId, FindingCandidate::actual)
                .containsExactly(tuple(invoice.id(), "PC-9"));
        // quem cita pedido inexistente já tem a divergência própria
        assertThat(world.find(INVOICE_WITHOUT_ORDER)).isEmpty();
    }

    @Test
    void aMissingOrderIsForgottenOnceTheUserPicksOne() {
        Order order = world.order("PC-1").item("UN", "1", "10").add();
        Invoice invoice = world.invoice().cites("PC-ERRADO").item("UN", "1", "10").add();
        world.linkByHand(invoice, order);

        assertThat(world.find(ORDER_REFERENCE_NOT_FOUND)).isEmpty();
        assertThat(world.find(INVOICE_WITHOUT_ORDER)).isEmpty();
    }

    @Test
    void anInvoiceWithoutReferenceNorLinkIsReported() {
        Order order = world.order("PC-1").item("UN", "1", "10").add();
        Invoice alone = invoiceOf(world.supplier);
        Invoice linked = invoiceOf(world.supplier);
        world.link(linked, order);
        world.invoice().cancelled().item("UN", "1", "10").add();
        // o usuário desfez o vínculo: o pedido existe, mas a nota ficou sem nenhum
        Invoice unlinked = world.invoice().cites("PC-1").item("UN", "1", "10").add();

        assertThat(world.find(INVOICE_WITHOUT_ORDER))
                .extracting(FindingCandidate::invoiceId)
                .containsExactly(alone.id(), unlinked.id());
    }

    @Test
    void anOrderPastItsDeliveryDateWithoutAnInvoiceIsReported() {
        Order late = world.order("PC-1").expected("2026-11-30").item("UN", "1", "10").add();
        world.order("PC-2").expected("2026-12-01").item("UN", "1", "10").add();
        world.order("PC-3").item("UN", "1", "10").add();
        Order invoiced = world.order("PC-4").expected("2026-10-01").item("UN", "1", "10").add();
        world.link(invoiceOf(world.supplier), invoiced);
        Order onlyCancelled = world.order("PC-5").expected("2026-10-01").item("UN", "1", "10").add();
        world.link(world.invoice().cancelled().item("UN", "1", "10").add(), onlyCancelled);

        assertThat(world.find(ORDER_NOT_INVOICED))
                .extracting(FindingCandidate::purchaseOrderId)
                .containsExactly(late.id(), onlyCancelled.id());
        assertThat(world.find(ORDER_NOT_INVOICED,
                new RuleSettings(true, Severity.LOW, Map.of(Parameter.GRACE_DAYS, new BigDecimal("5")))))
                .extracting(FindingCandidate::purchaseOrderId)
                .containsExactly(onlyCancelled.id());
    }
}
