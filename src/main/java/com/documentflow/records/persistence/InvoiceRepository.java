package com.documentflow.records.persistence;

import com.documentflow.records.domain.Invoice;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface InvoiceRepository extends JpaRepository<Invoice, UUID>, JpaSpecificationExecutor<Invoice> {

    Optional<Invoice> findByAccessKey(String accessKey);

    List<Invoice> findByAccessKeyIn(Collection<String> accessKeys);

    List<Invoice> findBySourceDocumentId(UUID sourceDocumentId);

    List<Invoice> findBySupplierIdInAndNumberIn(Collection<UUID> supplierIds, Collection<Integer> numbers);

    List<Invoice> findByCompanyIdInAndOrderReferenceIn(Collection<UUID> companyIds,
            Collection<String> orderReferences);
}
