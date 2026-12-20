package com.documentflow.document.persistence;

import com.documentflow.document.DocumentType;
import com.documentflow.document.domain.Document;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

/** Tudo aqui é filtrado pelo @TenantId: o mesmo hash em outra organização não aparece. */
public interface DocumentRepository extends JpaRepository<Document, UUID>, JpaSpecificationExecutor<Document> {

    Optional<Document> findBySha256(String sha256);

    boolean existsByStorageKey(String storageKey);

    List<Document> findByTypeAndRelatedAccessKeyNotNull(DocumentType type);

    List<Document> findByTypeAndRelatedAccessKey(DocumentType type, String relatedAccessKey);

    @Query("select distinct d.organizationId from Document d where d.type = :type and d.relatedAccessKey is not null")
    List<UUID> findOrganizationIdsWithAccessKey(DocumentType type);
}
