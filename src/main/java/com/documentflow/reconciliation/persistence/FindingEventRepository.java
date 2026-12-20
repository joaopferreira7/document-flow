package com.documentflow.reconciliation.persistence;

import com.documentflow.reconciliation.domain.FindingEvent;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FindingEventRepository extends JpaRepository<FindingEvent, UUID> {

    List<FindingEvent> findByFindingIdOrderBySeq(UUID findingId);
}
