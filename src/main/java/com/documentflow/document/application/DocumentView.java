package com.documentflow.document.application;

import com.documentflow.document.domain.Document;
import com.documentflow.document.domain.DocumentStatus;
import com.documentflow.document.DocumentType;
import java.time.Instant;
import java.util.UUID;

public record DocumentView(UUID id, DocumentType type, DocumentStatus status, String statusReason,
        String originalFilename, String contentType, long sizeBytes, String sha256, UUID companyId,
        String relatedAccessKey, UUID uploadedBy, Instant createdAt, Instant updatedAt) {

    static DocumentView of(Document d) {
        return new DocumentView(d.getId(), d.getType(), d.getStatus(), d.getStatusReason(), d.getOriginalFilename(),
                d.getContentType(), d.getSizeBytes(), d.getSha256(), d.getCompanyId(), d.getRelatedAccessKey(),
                d.getUploadedBy(), d.getCreatedAt(), d.getUpdatedAt());
    }
}
