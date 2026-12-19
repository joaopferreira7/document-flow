package com.documentflow.records.persistence;

import com.documentflow.records.domain.InvoiceSource;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InvoiceSourceRepository extends JpaRepository<InvoiceSource, UUID> {

    Optional<InvoiceSource> findByInvoiceIdAndDocumentId(UUID invoiceId, UUID documentId);

    Page<InvoiceSource> findByInvoiceIdOrderByCreatedAtAscIdAsc(UUID invoiceId, Pageable pageable);
}
