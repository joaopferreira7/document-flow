package com.documentflow.reconciliation.domain;

import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Uma conferência pedida: fica esperando até o job dela executar. */
@Entity
@Table(name = "reconciliation_run")
public class ReconciliationRun extends TenantEntity {

    public enum Trigger {
        /** Um documento foi importado. */
        IMPORT,
        /** Um vínculo ou o de-para mudou. */
        CHANGE,
        ON_DEMAND,
        /** A conferência diária, para as regras que dependem de prazo. */
        SCHEDULED
    }

    public enum Status {
        PENDING, SUCCEEDED, FAILED
    }

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger", nullable = false, length = 20, updatable = false)
    private Trigger trigger;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;

    @Column(name = "requested_by", updatable = false)
    private UUID requestedBy;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    /** A configuração usada, para explicar depois por que uma divergência surgiu. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "settings_snapshot")
    private Map<String, String> settingsSnapshot;

    @Column(name = "opened_count", nullable = false)
    private int openedCount;

    @Column(name = "reopened_count", nullable = false)
    private int reopenedCount;

    @Column(name = "resolved_count", nullable = false)
    private int resolvedCount;

    protected ReconciliationRun() {
    }

    public ReconciliationRun(UUID organizationId, Trigger trigger, UUID requestedBy, Instant requestedAt) {
        super(organizationId);
        this.trigger = trigger;
        this.requestedBy = requestedBy;
        this.requestedAt = requestedAt;
        this.status = Status.PENDING;
    }

    public void succeeded(Map<String, String> settings, int opened, int reopened, int resolved, Instant now) {
        this.status = Status.SUCCEEDED;
        this.settingsSnapshot = settings;
        this.openedCount = opened;
        this.reopenedCount = reopened;
        this.resolvedCount = resolved;
        this.finishedAt = now;
    }

    public void failed(Instant now) {
        this.status = Status.FAILED;
        this.finishedAt = now;
    }

    public Trigger getTrigger() {
        return trigger;
    }

    public Status getStatus() {
        return status;
    }

    public Instant getRequestedAt() {
        return requestedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public int getOpenedCount() {
        return openedCount;
    }

    public int getReopenedCount() {
        return reopenedCount;
    }

    public int getResolvedCount() {
        return resolvedCount;
    }
}
