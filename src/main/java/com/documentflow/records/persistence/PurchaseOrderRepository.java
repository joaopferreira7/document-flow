package com.documentflow.records.persistence;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.hibernate.jpa.HibernateHints;
import jakarta.persistence.QueryHint;
import com.documentflow.records.domain.PurchaseOrder;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface PurchaseOrderRepository
        extends JpaRepository<PurchaseOrder, UUID>, JpaSpecificationExecutor<PurchaseOrder> {

    List<PurchaseOrder> findByCompanyIdInAndOrderNumberIn(Collection<UUID> companyIds,
            Collection<String> orderNumbers);

    List<PurchaseOrder> findBySourceDocumentId(UUID sourceDocumentId);

    /** Tudo da organização atual, só para leitura: o Hibernate não acompanha mudanças nelas. */
    @QueryHints(@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true"))
    List<PurchaseOrder> findAllBy();

    /** Fora do contexto de uma organização, as de todas; dentro, só a atual. */
    @Query("select distinct r.organizationId from PurchaseOrder r")
    List<UUID> findOrganizationIds();
}
