package com.documentflow.records.persistence;

import com.documentflow.records.domain.InvoiceCancellation;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InvoiceCancellationRepository extends JpaRepository<InvoiceCancellation, UUID> {

    Optional<InvoiceCancellation> findByAccessKey(String accessKey);

    List<InvoiceCancellation> findByDocumentId(UUID documentId);
}
