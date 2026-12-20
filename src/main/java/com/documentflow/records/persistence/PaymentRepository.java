package com.documentflow.records.persistence;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.hibernate.jpa.HibernateHints;
import jakarta.persistence.QueryHint;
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

    /** Tudo da organização atual, só para leitura: o Hibernate não acompanha mudanças nelas. */
    @QueryHints(@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true"))
    List<Payment> findAllBy();

    /** Fora do contexto de uma organização, as de todas; dentro, só a atual. */
    @Query("select distinct r.organizationId from Payment r")
    List<UUID> findOrganizationIds();
}
