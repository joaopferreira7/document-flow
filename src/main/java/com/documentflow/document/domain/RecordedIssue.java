package com.documentflow.document.domain;

import com.documentflow.document.DocumentIssue;
import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.UUID;

/** Um {@link DocumentIssue} guardado, na ordem em que foi encontrado. */
@Entity
@Table(name = "document_issue")
public class RecordedIssue extends TenantEntity {

    @Column(name = "document_id", nullable = false, updatable = false)
    private UUID documentId;

    @Column(nullable = false, updatable = false)
    private int seq;

    @Column(nullable = false, length = 40, updatable = false)
    private String code;

    @Column(length = 100, updatable = false)
    private String field;

    @Column(name = "line_number", updatable = false)
    private Integer lineNumber;

    @Column(nullable = false, length = 300, updatable = false)
    private String message;

    protected RecordedIssue() {
    }

    public RecordedIssue(UUID organizationId, UUID documentId, int seq, DocumentIssue issue) {
        super(organizationId);
        this.documentId = documentId;
        this.seq = seq;
        this.code = issue.code();
        this.field = issue.field();
        this.lineNumber = issue.lineNumber();
        this.message = issue.message();
    }

    public DocumentIssue toIssue() {
        return new DocumentIssue(code, field, lineNumber, message);
    }
}
