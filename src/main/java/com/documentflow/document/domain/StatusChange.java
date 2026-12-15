package com.documentflow.document.domain;

import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Uma linha do histórico: de qual estado para qual, quando, por quem e por quê. Só inserção. */
@Entity
@Table(name = "document_status_history")
public class StatusChange extends TenantEntity {

    @Column(name = "document_id", nullable = false, updatable = false)
    private UUID documentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 20, updatable = false)
    private DocumentStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 20, updatable = false)
    private DocumentStatus toStatus;

    @Column(length = 500, updatable = false)
    private String reason;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    /** Gerado pelo banco; só serve para ordenar o histórico. */
    @Column(insertable = false, updatable = false)
    private Long seq;

    protected StatusChange() {
    }

    public StatusChange(UUID organizationId, UUID documentId, DocumentStatus fromStatus, DocumentStatus toStatus,
            String reason, UUID actorUserId, Instant occurredAt) {
        super(organizationId);
        this.documentId = documentId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.reason = reason;
        this.actorUserId = actorUserId;
        this.occurredAt = occurredAt;
    }

    public DocumentStatus getFromStatus() {
        return fromStatus;
    }

    public DocumentStatus getToStatus() {
        return toStatus;
    }

    public String getReason() {
        return reason;
    }

    public UUID getActorUserId() {
        return actorUserId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
