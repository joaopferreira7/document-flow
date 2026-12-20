package com.documentflow.reconciliation.persistence;

import com.documentflow.reconciliation.domain.InvoiceItemLink;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface InvoiceItemLinkRepository extends JpaRepository<InvoiceItemLink, UUID>, JpaSpecificationExecutor<InvoiceItemLink> {

    List<InvoiceItemLink> findByInvoiceIdIn(Collection<UUID> invoiceIds);

    /** Os vínculos ativos da organização atual. */
    List<InvoiceItemLink> findByRejectedFalse();
}
