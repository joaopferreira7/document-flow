package com.documentflow.document.persistence;

import com.documentflow.document.domain.Document;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** Tudo aqui é filtrado pelo @TenantId: o mesmo hash em outra organização não aparece. */
public interface DocumentRepository extends JpaRepository<Document, UUID>, JpaSpecificationExecutor<Document> {

    Optional<Document> findBySha256(String sha256);

    boolean existsByStorageKey(String storageKey);
}
