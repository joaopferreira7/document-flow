package com.documentflow.records.persistence;

import org.springframework.data.jpa.repository.QueryHints;
import org.hibernate.jpa.HibernateHints;
import jakarta.persistence.QueryHint;
import com.documentflow.records.domain.PurchaseOrderItem;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PurchaseOrderItemRepository extends JpaRepository<PurchaseOrderItem, UUID> {

    List<PurchaseOrderItem> findByPurchaseOrderIdInOrderByLineNumber(Collection<UUID> purchaseOrderIds);

    /** Tudo da organização atual, só para leitura: o Hibernate não acompanha mudanças nelas. */
    @QueryHints(@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true"))
    List<PurchaseOrderItem> findAllBy();
}
