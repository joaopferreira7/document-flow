package com.documentflow.reconciliation.rules;

import com.documentflow.records.RecordsSnapshot.Invoice;
import com.documentflow.records.RecordsSnapshot.Order;
import com.documentflow.records.RecordsSnapshot.Payment;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** Monta um {@link FindingCandidate}: a que ele se refere, o que o identifica e o que foi comparado. */
final class FindingBuilder {

    private final RuleCode code;
    private final Severity severity;
    private final Consumer<FindingCandidate> sink;
    private final Map<String, String> details = new TreeMap<>();
    private List<String> keys = List.of();
    private UUID companyId;
    private UUID invoiceId;
    private UUID purchaseOrderId;
    private UUID paymentId;
    private UUID documentId;

    FindingBuilder(RuleCode code, Severity severity, Consumer<FindingCandidate> sink) {
        this.code = code;
        this.severity = severity;
        this.sink = sink;
    }

    /** As chaves de negócio que, com a regra, identificam a divergência. */
    FindingBuilder keys(Object... values) {
        keys = Stream.of(values).map(String::valueOf).toList();
        return this;
    }

    FindingBuilder about(Invoice invoice) {
        companyId = invoice.companyId();
        invoiceId = invoice.id();
        return this;
    }

    FindingBuilder about(Order order) {
        if (companyId == null) {
            companyId = order.companyId();
        }
        purchaseOrderId = order.id();
        return this;
    }

    FindingBuilder about(Payment payment) {
        if (companyId == null) {
            companyId = payment.companyId();
        }
        paymentId = payment.id();
        return this;
    }

    FindingBuilder document(UUID id) {
        documentId = id;
        return this;
    }

    FindingBuilder detail(String name, Object value) {
        details.put(name, String.valueOf(value));
        return this;
    }

    void values(String expected, String actual) {
        sink.accept(new FindingCandidate(code, severity, keys, companyId, invoiceId, purchaseOrderId, paymentId,
                documentId, expected, actual, details));
    }
}
