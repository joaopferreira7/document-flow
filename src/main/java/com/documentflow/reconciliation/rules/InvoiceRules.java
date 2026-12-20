package com.documentflow.reconciliation.rules;

import static com.documentflow.reconciliation.rules.AbstractRule.rule;
import static com.documentflow.reconciliation.rules.AbstractRule.simple;

import com.documentflow.records.RecordsSnapshot.Invoice;
import com.documentflow.records.RecordsSnapshot.InvoiceItem;
import com.documentflow.records.RecordsSnapshot.Order;
import com.documentflow.records.RecordsSnapshot.Resubmission;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/** Fornecedor, empresa, reenvios, número repetido e o que deveria existir e não existe. */
final class InvoiceRules {

    /** Os 8 primeiros caracteres do CNPJ identificam a empresa; os demais, a filial. */
    private static final int ROOT = 8;

    private InvoiceRules() {
    }

    static List<ValidationRule> all() {
        return List.of(
                simple(RuleCode.SUPPLIER_TAX_ID_MISMATCH, InvoiceRules::supplierMismatch),
                simple(RuleCode.COMPANY_MISMATCH, InvoiceRules::companyMismatch),
                simple(RuleCode.INVOICE_DUPLICATE_SUBMISSION, InvoiceRules::duplicateSubmission),
                simple(RuleCode.INVOICE_NUMBER_REUSED, InvoiceRules::numberReused),
                simple(RuleCode.ORDER_REFERENCE_NOT_FOUND, InvoiceRules::orderReferenceNotFound),
                simple(RuleCode.INVOICE_WITHOUT_ORDER, InvoiceRules::withoutOrder),
                rule(RuleCode.ORDER_NOT_INVOICED, InvoiceRules::orderNotInvoiced),
                rule(RuleCode.DANFE_WITHOUT_XML, InvoiceRules::danfeWithoutXml));
    }

    private static void supplierMismatch(ReconciliationContext context, AbstractRule.Findings found) {
        for (Invoice invoice : context.activeInvoices()) {
            for (ReconciliationContext.OrderLink link : context.orderLinksOf(invoice.id())) {
                Order order = context.order(link.purchaseOrderId());
                if (order == null || order.supplierId().equals(invoice.supplierId())) {
                    continue;
                }
                String expected = context.supplierTaxId(order.supplierId());
                String actual = context.supplierTaxId(invoice.supplierId());
                FindingBuilder finding = sameRoot(expected, actual)
                        ? found.addMinor(Severity.LOW) : found.add();
                finding.keys(invoice.id(), order.id()).about(invoice).about(order)
                        .detail("orderNumber", order.orderNumber())
                        .values(expected, actual);
            }
        }
    }

    private static boolean sameRoot(String first, String second) {
        return first.length() == 14 && second.length() == 14 && first.regionMatches(0, second, 0, ROOT);
    }

    private static void companyMismatch(ReconciliationContext context, AbstractRule.Findings found) {
        for (Invoice invoice : context.activeInvoices()) {
            for (ReconciliationContext.OrderLink link : context.orderLinksOf(invoice.id())) {
                Order order = context.order(link.purchaseOrderId());
                if (order == null || order.companyId().equals(invoice.companyId())) {
                    continue;
                }
                found.add().keys(invoice.id(), order.id()).about(invoice).about(order)
                        .detail("orderNumber", order.orderNumber())
                        .values(context.companyTaxId(order.companyId()), context.companyTaxId(invoice.companyId()));
            }
        }
    }

    private static void duplicateSubmission(ReconciliationContext context, AbstractRule.Findings found) {
        for (Invoice invoice : context.activeInvoices()) {
            for (Resubmission copy : invoice.resubmissions()) {
                FindingBuilder finding = copy.contentDiffers() ? found.add() : found.addMinor(Severity.LOW);
                finding.keys(invoice.id(), copy.documentId()).about(invoice).document(copy.documentId())
                        .detail("contentDiffers", copy.contentDiffers())
                        .values(Format.money(invoice.totalAmount()), Format.money(copy.totalAmount()));
            }
        }
    }

    private static void numberReused(ReconciliationContext context, AbstractRule.Findings found) {
        record Numbering(UUID supplierId, int series, int number) {
        }
        Map<Numbering, List<Invoice>> byNumber = context.activeInvoices().stream()
                .collect(Collectors.groupingBy(i -> new Numbering(i.supplierId(), i.series(), i.number()),
                        LinkedHashMap::new, Collectors.toList()));
        byNumber.forEach((numbering, invoices) -> {
            if (invoices.size() < 2) {
                return;
            }
            // a divergência fica na mais recente: foi ela que repetiu o número
            Invoice latest = invoices.getLast();
            found.add().keys(numbering.supplierId(), numbering.series(), numbering.number()).about(latest)
                    .detail("series", numbering.series())
                    .detail("number", numbering.number())
                    .detail("accessKeys", invoices.stream().map(Invoice::accessKey).sorted()
                            .collect(Collectors.joining(",")))
                    .values("1", Integer.toString(invoices.size()));
        });
    }

    /** Os números de pedido que a nota cita e que a empresa dela não tem. O item sem o seu usa o da nota. */
    private static Set<String> missingOrders(ReconciliationContext context, Set<String> existing, Invoice invoice) {
        // quem tem pedido escolhido à mão já resolveu a referência
        if (context.orderLinksOf(invoice.id()).stream().anyMatch(ReconciliationContext.OrderLink::manual)) {
            return Set.of();
        }
        Set<String> missing = new TreeSet<>();
        for (InvoiceItem item : invoice.items()) {
            String cited = item.orderReference() != null ? item.orderReference() : invoice.orderReference();
            if (cited != null && !existing.contains(invoice.companyId() + " " + cited)) {
                missing.add(cited);
            }
        }
        return missing;
    }

    private static Set<String> orderNumbers(ReconciliationContext context) {
        return context.orders().stream()
                .map(o -> o.companyId() + " " + o.orderNumber())
                .collect(Collectors.toCollection(HashSet::new));
    }

    private static void orderReferenceNotFound(ReconciliationContext context, AbstractRule.Findings found) {
        Set<String> existing = orderNumbers(context);
        for (Invoice invoice : context.activeInvoices()) {
            for (String number : missingOrders(context, existing, invoice)) {
                found.add().keys(invoice.id(), number).about(invoice).values("pedido cadastrado", number);
            }
        }
    }

    private static void withoutOrder(ReconciliationContext context, AbstractRule.Findings found) {
        Set<String> existing = orderNumbers(context);
        for (Invoice invoice : context.activeInvoices()) {
            if (context.orderLinksOf(invoice.id()).isEmpty()
                    && missingOrders(context, existing, invoice).isEmpty()) {
                found.add().keys(invoice.id()).about(invoice).values("pedido vinculado", "nenhum");
            }
        }
    }

    /** O dia em que o PDF chegou é o prazo para o XML; os dias de folga o adiam. */
    private static void danfeWithoutXml(ReconciliationContext context, RuleSettings settings,
            AbstractRule.Findings found) {
        // nota cancelada também conta: o XML dela chegou
        Set<String> received = context.invoices().stream().map(Invoice::accessKey).collect(Collectors.toSet());
        long grace = settings.get(Parameter.GRACE_DAYS).longValue();
        Set<String> seen = new HashSet<>();
        for (ReconciliationContext.Danfe danfe : context.danfes()) {
            // os PDFs vêm do mais antigo para o mais novo: a divergência é uma por chave, sobre o primeiro
            if (received.contains(danfe.accessKey()) || !seen.add(danfe.accessKey())
                    || !danfe.receivedOn().plusDays(grace).isBefore(context.today())) {
                continue;
            }
            found.add().keys(danfe.accessKey()).document(danfe.documentId())
                    .detail("accessKey", danfe.accessKey())
                    .values("XML da nota", "só o DANFE");
        }
    }

    private static void orderNotInvoiced(ReconciliationContext context, RuleSettings settings,
            AbstractRule.Findings found) {
        Set<UUID> invoiced = context.activeInvoices().stream()
                .flatMap(i -> context.orderLinksOf(i.id()).stream())
                .map(ReconciliationContext.OrderLink::purchaseOrderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        long grace = settings.get(Parameter.GRACE_DAYS).longValue();
        context.orders().stream()
                .filter(o -> !invoiced.contains(o.id()) && o.expectedDeliveryDate() != null
                        && o.expectedDeliveryDate().plusDays(grace).isBefore(context.today()))
                .sorted(Comparator.comparing(Order::orderNumber))
                .forEach(o -> found.add().keys(o.id()).about(o)
                        .detail("orderNumber", o.orderNumber())
                        .values(o.expectedDeliveryDate().toString(), "sem nota"));
    }
}
