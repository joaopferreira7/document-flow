package com.documentflow.records.persistence;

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
}
