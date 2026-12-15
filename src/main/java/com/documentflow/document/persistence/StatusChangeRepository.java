package com.documentflow.document.persistence;

import com.documentflow.document.domain.StatusChange;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StatusChangeRepository extends JpaRepository<StatusChange, UUID> {

    Page<StatusChange> findByDocumentId(UUID documentId, Pageable pageable);
}
