package com.documentflow.reconciliation.persistence;

import com.documentflow.reconciliation.domain.Finding;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface FindingRepository extends JpaRepository<Finding, UUID>, JpaSpecificationExecutor<Finding> {

    /** Todas as da organização atual. */
    List<Finding> findAllBy();
}
