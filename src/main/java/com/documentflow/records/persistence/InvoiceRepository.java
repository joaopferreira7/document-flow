package com.documentflow.records.persistence;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.hibernate.jpa.HibernateHints;
import jakarta.persistence.QueryHint;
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

    /** Tudo da organização atual, só para leitura: o Hibernate não acompanha mudanças nelas. */
    @QueryHints(@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true"))
    List<Invoice> findAllBy();

    /** Fora do contexto de uma organização, as de todas; dentro, só a atual. */
    @Query("select distinct r.organizationId from Invoice r")
    List<UUID> findOrganizationIds();
}
