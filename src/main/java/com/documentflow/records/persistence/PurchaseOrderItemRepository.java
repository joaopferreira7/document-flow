package com.documentflow.records.persistence;

import com.documentflow.records.domain.PurchaseOrderItem;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PurchaseOrderItemRepository extends JpaRepository<PurchaseOrderItem, UUID> {

    List<PurchaseOrderItem> findByPurchaseOrderIdInOrderByLineNumber(Collection<UUID> purchaseOrderIds);
}
