package com.documentflow.reconciliation.rules;

import static com.documentflow.reconciliation.rules.AbstractRule.rule;
import static com.documentflow.reconciliation.rules.AbstractRule.simple;

import com.documentflow.records.RecordsSnapshot.Installment;
import com.documentflow.records.RecordsSnapshot.Invoice;
import com.documentflow.records.RecordsSnapshot.Payment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/** Pagamentos duplicados, a mais, a menos, sem nota, de nota cancelada e duplicatas vencidas. */
final class PaymentRules {

    private static final ZoneId BRAZIL = ZoneId.of("America/Sao_Paulo");

    private PaymentRules() {
    }

    static List<ValidationRule> all() {
        return List.of(
                simple(RuleCode.PAYMENT_DUPLICATE, PaymentRules::duplicate),
                rule(RuleCode.PAYMENT_AMOUNT_MISMATCH, PaymentRules::amountMismatch),
                rule(RuleCode.INSTALLMENT_UNPAID, PaymentRules::installmentUnpaid),
                simple(RuleCode.PAYMENT_WITHOUT_INVOICE, PaymentRules::withoutInvoice),
                simple(RuleCode.CANCELLED_INVOICE_PAID, PaymentRules::cancelledPaid));
    }

    /**
     * Mesma empresa, fornecedor, valor e dia, ligados à mesma nota ou a nenhuma. Sem nota no sistema,
     * ainda precisam citar a mesma: dois pagamentos que citam notas diferentes não são repetição.
     */
    private static void duplicate(ReconciliationContext context, AbstractRule.Findings found) {
        record Group(UUID companyId, UUID supplierId, String amount, LocalDate date, UUID invoiceId, String cited) {
        }
        Map<Group, List<Payment>> groups = new LinkedHashMap<>();
        for (Payment payment : context.payments()) {
            List<ReconciliationContext.PaymentLink> links = context.linksOfPayment(payment.id());
            List<UUID> invoices = links.isEmpty() ? Collections.singletonList(null)
                    : links.stream().map(ReconciliationContext.PaymentLink::invoiceId).toList();
            String cited = !links.isEmpty() ? ""
                    : payment.invoiceAccessKey() != null ? payment.invoiceAccessKey()
                            : payment.invoiceNumber() != null ? payment.invoiceNumber().toString() : "";
            for (UUID invoiceId : invoices) {
                groups.computeIfAbsent(new Group(payment.companyId(), payment.supplierId(),
                                Format.money(payment.amount()), payment.paymentDate(), invoiceId, cited),
                        key -> new ArrayList<>()).add(payment);
            }
        }
        groups.forEach((group, payments) -> {
            if (payments.size() < 2) {
                return;
            }
            FindingBuilder finding = found.add().keys(group.companyId(), group.supplierId(), group.amount(),
                    group.date(), group.invoiceId() != null ? group.invoiceId() : group.cited());
            if (group.invoiceId() != null) {
                finding.about(context.invoice(group.invoiceId()));
            }
            finding.about(payments.getFirst())
                    .detail("amount", group.amount())
                    .detail("paymentDate", group.date())
                    .detail("references", payments.stream().map(Payment::externalReference)
                            .collect(Collectors.joining(",")))
                    .values("1", Integer.toString(payments.size()));
        });
    }

    private static void amountMismatch(ReconciliationContext context, RuleSettings settings,
            AbstractRule.Findings found) {
        BigDecimal tolerance = settings.get(Parameter.AMOUNT);
        for (Invoice invoice : context.activeInvoices()) {
            BigDecimal paid = context.paid(invoice.id());
            if (paid.signum() == 0) {
                continue;
            }
            // com juros de parcelamento as duplicatas somam mais que a nota: pagá-las é certo
            BigDecimal billed = invoice.installments().stream().map(Installment::amount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .max(invoice.totalAmount());
            if (paid.subtract(billed).compareTo(tolerance) > 0) {
                found.add().keys(invoice.id()).about(invoice)
                        .values(Format.money(billed), Format.money(paid));
                continue;
            }
            shortfall(context, settings, invoice, paid).ifPresent(
                    part -> found.addMinor(Severity.MEDIUM).keys(invoice.id()).about(invoice)
                            .detail("dueDate", part.dueDate())
                            .values(Format.money(part.due()), Format.money(part.covered())));
        }
        // o valor alocado só é conferido ao vincular; um CSV novo pode reduzir o pagamento depois
        for (Payment payment : context.payments()) {
            BigDecimal allocated = context.linksOfPayment(payment.id()).stream()
                    .map(ReconciliationContext.PaymentLink::allocatedAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            if (allocated.subtract(payment.amount()).compareTo(tolerance) > 0) {
                found.add().keys("payment", payment.id()).about(payment)
                        .detail("reference", payment.externalReference())
                        .values(Format.money(payment.amount()), Format.money(allocated));
            }
        }
    }

    /** Uma parcela vencida, o que ela cobra e quanto dela os pagamentos cobriram. */
    private record Coverage(int seq, LocalDate dueDate, BigDecimal due, BigDecimal covered) {
    }

    /** Os pagamentos cobrem as parcelas na ordem do vencimento. */
    private static List<Coverage> coverage(Invoice invoice, BigDecimal paid) {
        List<Coverage> result = new ArrayList<>();
        BigDecimal left = paid;
        List<Installment> ordered = invoice.installments().stream()
                .sorted(Comparator.comparing(Installment::dueDate, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparingInt(Installment::seq))
                .toList();
        for (Installment installment : ordered) {
            BigDecimal covered = left.min(installment.amount());
            left = left.subtract(covered);
            result.add(new Coverage(installment.seq(), installment.dueDate(), installment.amount(), covered));
        }
        return result;
    }

    private static boolean overdue(ReconciliationContext context, RuleSettings settings, LocalDate dueDate) {
        return dueDate != null
                && dueDate.plusDays(settings.get(Parameter.GRACE_DAYS).longValue()).isBefore(context.today());
    }

    /** A parcela vencida e paga só em parte; sem parcelas, a nota paga só em parte. */
    private static Optional<Coverage> shortfall(ReconciliationContext context, RuleSettings settings,
            Invoice invoice, BigDecimal paid) {
        List<Coverage> parts = invoice.installments().isEmpty()
                ? List.of(new Coverage(0, LocalDate.ofInstant(invoice.issuedAt(), BRAZIL), invoice.totalAmount(),
                        paid.min(invoice.totalAmount())))
                : coverage(invoice, paid);
        return parts.stream()
                .filter(c -> c.covered().signum() > 0 && overdue(context, settings, c.dueDate())
                        && c.due().subtract(c.covered()).compareTo(settings.get(Parameter.AMOUNT)) > 0)
                .findFirst();
    }

    /** Só a parcela sem um centavo: a paga em parte já é valor divergente. */
    private static void installmentUnpaid(ReconciliationContext context, RuleSettings settings,
            AbstractRule.Findings found) {
        for (Invoice invoice : context.activeInvoices()) {
            for (Coverage part : coverage(invoice, context.paid(invoice.id()))) {
                if (part.covered().signum() == 0 && part.due().signum() > 0
                        && overdue(context, settings, part.dueDate())) {
                    found.add().keys(invoice.id(), part.seq()).about(invoice)
                            .detail("installment", part.seq())
                            .detail("dueDate", part.dueDate())
                            .values(Format.money(part.due()), "0.00");
                }
            }
        }
    }

    private static void withoutInvoice(ReconciliationContext context, AbstractRule.Findings found) {
        for (Payment payment : context.payments()) {
            if (context.linksOfPayment(payment.id()).isEmpty()) {
                found.add().keys(payment.id()).about(payment)
                        .detail("reference", payment.externalReference())
                        .detail("paymentDate", payment.paymentDate())
                        .values("nota vinculada", Format.money(payment.amount()));
            }
        }
    }

    private static void cancelledPaid(ReconciliationContext context, AbstractRule.Findings found) {
        for (Invoice invoice : context.invoices()) {
            BigDecimal paid = context.paid(invoice.id());
            if (!invoice.active() && paid.signum() > 0) {
                found.add().keys(invoice.id()).about(invoice).values("0.00", Format.money(paid));
            }
        }
    }
}
