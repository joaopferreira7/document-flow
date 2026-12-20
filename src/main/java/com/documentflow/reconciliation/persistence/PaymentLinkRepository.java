package com.documentflow.reconciliation.persistence;

import com.documentflow.reconciliation.domain.PaymentLink;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface PaymentLinkRepository extends JpaRepository<PaymentLink, UUID>, JpaSpecificationExecutor<PaymentLink> {

    List<PaymentLink> findByPaymentIdIn(Collection<UUID> paymentIds);

    List<PaymentLink> findByInvoiceIdIn(Collection<UUID> invoiceIds);

    /** Os vínculos ativos da organização atual. */
    List<PaymentLink> findByRejectedFalse();
}
