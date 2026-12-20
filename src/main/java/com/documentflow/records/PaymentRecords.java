package com.documentflow.records;

import com.documentflow.audit.AuditLog;
import com.documentflow.records.domain.Payment;
import com.documentflow.records.persistence.PaymentRepository;
import com.documentflow.shared.tenant.TenantContext;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Grava os pagamentos de um CSV, identificados pela empresa e pela referência externa. Reimportar
 * atualiza, e o arquivo enviado por último vale, como nos pedidos.
 */
@Service
public class PaymentRecords {

    public record Incoming(UUID companyId, UUID supplierId, PaymentContent content) {
    }

    private record Key(UUID companyId, String externalReference) {
    }

    private final PaymentRepository payments;
    private final CsvImportLock lock;
    private final AuditLog audit;

    PaymentRecords(PaymentRepository payments, CsvImportLock lock, AuditLog audit) {
        this.payments = payments;
        this.lock = lock;
        this.audit = audit;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID documentId, Instant uploadedAt, UUID uploadedBy, List<Incoming> incoming) {
        UUID organizationId = TenantContext.current();
        lock.acquire(organizationId);

        Map<Key, Payment> existing = payments.findByCompanyIdInAndExternalReferenceIn(
                        incoming.stream().map(Incoming::companyId).collect(Collectors.toSet()),
                        incoming.stream().map(i -> i.content().externalReference()).collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(p -> new Key(p.getCompanyId(), p.getExternalReference()),
                        Function.identity()));

        for (Incoming next : incoming) {
            Payment payment = existing.get(new Key(next.companyId(), next.content().externalReference()));
            if (payment == null) {
                payment = new Payment(organizationId, next.companyId(), next.content().externalReference());
                payment.update(next.supplierId(), documentId, uploadedAt, next.content());
                payments.save(payment);
            } else if (payment.getSourceDocumentId().equals(documentId)
                    || !uploadedAt.isBefore(payment.getSourceUploadedAt())) {
                boolean changed = !payment.getSupplierId().equals(next.supplierId())
                        || !payment.content().equals(next.content());
                payment.update(next.supplierId(), documentId, uploadedAt, next.content());
                if (changed) {
                    audit.record(organizationId, uploadedBy, "PAYMENT_REPLACED", "payment", payment.getId(),
                            Map.of("documentId", documentId.toString()));
                }
            }
        }
    }
}
