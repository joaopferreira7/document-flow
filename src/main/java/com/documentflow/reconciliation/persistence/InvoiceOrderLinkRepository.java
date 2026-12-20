package com.documentflow.reconciliation.persistence;

import com.documentflow.reconciliation.domain.InvoiceOrderLink;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface InvoiceOrderLinkRepository extends JpaRepository<InvoiceOrderLink, UUID>, JpaSpecificationExecutor<InvoiceOrderLink> {

    List<InvoiceOrderLink> findByInvoiceIdIn(Collection<UUID> invoiceIds);

    List<InvoiceOrderLink> findByPurchaseOrderIdIn(Collection<UUID> purchaseOrderIds);

    /** Os vínculos ativos da organização atual. */
    List<InvoiceOrderLink> findByRejectedFalse();
}
