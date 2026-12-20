package com.documentflow.records.persistence;

import com.documentflow.records.domain.Payment;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface PaymentRepository extends JpaRepository<Payment, UUID>, JpaSpecificationExecutor<Payment> {

    List<Payment> findByCompanyIdInAndExternalReferenceIn(Collection<UUID> companyIds,
            Collection<String> externalReferences);

    List<Payment> findBySourceDocumentId(UUID sourceDocumentId);

    List<Payment> findByInvoiceAccessKeyIn(Collection<String> accessKeys);

    List<Payment> findBySupplierIdInAndInvoiceNumberIn(Collection<UUID> supplierIds, Collection<Integer> numbers);
}
