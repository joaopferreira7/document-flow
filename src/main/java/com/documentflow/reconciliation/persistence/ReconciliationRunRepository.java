package com.documentflow.reconciliation.persistence;

import com.documentflow.reconciliation.domain.ReconciliationRun;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReconciliationRunRepository extends JpaRepository<ReconciliationRun, UUID> {

    Optional<ReconciliationRun> findByStatus(ReconciliationRun.Status status);

    Page<ReconciliationRun> findAllByOrderByRequestedAtDescIdDesc(Pageable pageable);
}
