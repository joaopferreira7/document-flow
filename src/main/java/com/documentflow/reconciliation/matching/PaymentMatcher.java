package com.documentflow.reconciliation.matching;

import com.documentflow.records.RecordsLookup.InvoiceFacts;
import com.documentflow.records.RecordsLookup.PaymentFacts;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A nota que um pagamento quita: pela chave de acesso ou, sem ela, pelo número da nota e o
 * fornecedor. Valor e data parecidos não criam vínculo.
 */
public final class PaymentMatcher {

    public record Match(UUID invoiceId, MatchMethod method) {
    }

    private PaymentMatcher() {
    }

    /**
     * @param invoices         notas que podem ser a paga; as que não servem são ignoradas
     * @param rejectedInvoices notas que um usuário desvinculou deste pagamento
     */
    public static Optional<Match> match(PaymentFacts payment, List<InvoiceFacts> invoices,
            Set<UUID> rejectedInvoices) {
        List<InvoiceFacts> ofCompany = invoices.stream()
                .filter(i -> i.companyId().equals(payment.companyId()))
                .toList();
        if (payment.invoiceAccessKey() != null) {
            return ofCompany.stream()
                    .filter(i -> i.accessKey().equals(payment.invoiceAccessKey()))
                    .findFirst()
                    .filter(i -> !rejectedInvoices.contains(i.id()))
                    .map(i -> new Match(i.id(), MatchMethod.ACCESS_KEY));
        }
        if (payment.invoiceNumber() == null) {
            return Optional.empty();
        }
        List<InvoiceFacts> numbered = ofCompany.stream()
                .filter(i -> i.supplierId().equals(payment.supplierId()) && i.number() == payment.invoiceNumber())
                .toList();
        // mais de uma série ou de um ano: vale a única que não foi cancelada, se houver só uma
        if (numbered.size() > 1) {
            numbered = numbered.stream().filter(InvoiceFacts::active).toList();
        }
        return numbered.size() != 1 ? Optional.empty()
                : Optional.of(numbered.getFirst())
                        .filter(i -> !rejectedInvoices.contains(i.id()))
                        .map(i -> new Match(i.id(), MatchMethod.INVOICE_NUMBER));
    }
}
