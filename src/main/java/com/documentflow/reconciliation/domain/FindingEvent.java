package com.documentflow.reconciliation.domain;

import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Uma linha do histórico de uma divergência. Só inserção. */
@Entity
@Table(name = "finding_event")
public class FindingEvent extends TenantEntity {

    @Column(name = "finding_id", nullable = false, updatable = false)
    private UUID findingId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private FindingAction action;

    /** Nulo quando foi a conferência. */
    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(length = 500, updatable = false)
    private String comment;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    /** Gerado pelo banco; só serve para ordenar o histórico. */
    @Column(insertable = false, updatable = false)
    private Long seq;

    protected FindingEvent() {
    }

    public FindingEvent(UUID organizationId, UUID findingId, FindingAction action, UUID actorUserId, String comment,
            Instant occurredAt) {
        super(organizationId);
        this.findingId = findingId;
        this.action = action;
        this.actorUserId = actorUserId;
        this.comment = comment;
        this.occurredAt = occurredAt;
    }

    public FindingAction getAction() {
        return action;
    }

    public UUID getActorUserId() {
        return actorUserId;
    }

    public String getComment() {
        return comment;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
