package com.documentflow.records.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.QueryHints;
import org.hibernate.jpa.HibernateHints;
import jakarta.persistence.QueryHint;
import com.documentflow.records.domain.InvoiceSource;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InvoiceSourceRepository extends JpaRepository<InvoiceSource, UUID> {

    Optional<InvoiceSource> findByInvoiceIdAndDocumentId(UUID invoiceId, UUID documentId);

    Page<InvoiceSource> findByInvoiceIdOrderByCreatedAtAscIdAsc(UUID invoiceId, Pageable pageable);

    /** Tudo da organização atual, só para leitura: o Hibernate não acompanha mudanças nelas. */
    @QueryHints(@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true"))
    List<InvoiceSource> findAllBy();
}
