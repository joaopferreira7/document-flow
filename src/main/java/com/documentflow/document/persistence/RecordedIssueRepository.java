package com.documentflow.document.persistence;

import com.documentflow.document.domain.RecordedIssue;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface RecordedIssueRepository extends JpaRepository<RecordedIssue, UUID> {

    Page<RecordedIssue> findByDocumentIdOrderBySeq(UUID documentId, Pageable pageable);

    /** Chame só com o id de um documento já lido pela organização atual. */
    @Modifying
    @Query("delete from RecordedIssue i where i.documentId = :documentId")
    void deleteByDocumentId(UUID documentId);
}
