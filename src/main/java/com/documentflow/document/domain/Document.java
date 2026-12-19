package com.documentflow.document.domain;

import com.documentflow.document.DocumentType;
import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.UUID;

/**
 * Arquivo enviado. O conteúdo original nunca muda: só o estado.
 * O que só a leitura descobre (empresa, chave de acesso, versão do extrator) fica vazio até lá.
 */
@Entity
@Table(name = "document")
public class Document extends TenantEntity {

    @Column(name = "company_id")
    private UUID companyId;

    @Column(name = "uploaded_by", nullable = false, updatable = false)
    private UUID uploadedBy;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30, updatable = false)
    private DocumentType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DocumentStatus status;

    @Column(name = "status_reason", length = 500)
    private String statusReason;

    @Column(name = "original_filename", nullable = false, updatable = false)
    private String originalFilename;

    @Column(name = "content_type", nullable = false, length = 100, updatable = false)
    private String contentType;

    @Column(name = "size_bytes", nullable = false, updatable = false)
    private long sizeBytes;

    @Column(nullable = false, length = 64, updatable = false)
    private String sha256;

    @Column(name = "storage_key", nullable = false, length = 100, updatable = false)
    private String storageKey;

    @Column(name = "related_access_key", length = 44)
    private String relatedAccessKey;

    @Column(name = "extractor_version", length = 20)
    private String extractorVersion;

    @Version
    private long version;

    protected Document() {
    }

    public Document(UUID organizationId, UUID uploadedBy, DocumentType type, String originalFilename,
            String contentType, long sizeBytes, String sha256, String storageKey) {
        super(organizationId);
        this.uploadedBy = uploadedBy;
        this.type = type;
        this.status = DocumentStatus.QUEUED;
        this.originalFilename = originalFilename;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.sha256 = sha256;
        this.storageKey = storageKey;
    }

    /** Só as transições do diagrama (docs/ARCHITECTURE.md, seção 7). */
    public void moveTo(DocumentStatus next, String reason) {
        if (!status.canMoveTo(next)) {
            throw new IllegalStateException("Transição inválida: " + status + " -> " + next);
        }
        this.status = next;
        this.statusReason = reason;
    }

    /** O que a leitura do conteúdo descobriu. A empresa pode continuar desconhecida. */
    public void describeContent(UUID companyId, String accessKey, String extractorVersion) {
        this.companyId = companyId;
        this.relatedAccessKey = accessKey;
        this.extractorVersion = extractorVersion;
    }

    public void assignCompany(UUID companyId) {
        this.companyId = companyId;
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public String getRelatedAccessKey() {
        return relatedAccessKey;
    }

    public String getExtractorVersion() {
        return extractorVersion;
    }

    public UUID getUploadedBy() {
        return uploadedBy;
    }

    public DocumentType getType() {
        return type;
    }

    public DocumentStatus getStatus() {
        return status;
    }

    public String getStatusReason() {
        return statusReason;
    }

    public String getOriginalFilename() {
        return originalFilename;
    }

    public String getContentType() {
        return contentType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public String getSha256() {
        return sha256;
    }

    public String getStorageKey() {
        return storageKey;
    }
}
