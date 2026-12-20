package com.documentflow.registry.persistence;

import com.documentflow.registry.domain.ItemCodeMapping;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ItemCodeMappingRepository extends JpaRepository<ItemCodeMapping, UUID> {

    Page<ItemCodeMapping> findBySupplierIdOrderBySupplierCodeAsc(UUID supplierId, Pageable pageable);

    Optional<ItemCodeMapping> findBySupplierIdAndSupplierCode(UUID supplierId, String supplierCode);

    List<ItemCodeMapping> findBySupplierIdIn(Collection<UUID> supplierIds);
}
