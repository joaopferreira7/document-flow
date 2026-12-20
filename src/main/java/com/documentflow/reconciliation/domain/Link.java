package com.documentflow.reconciliation.domain;

import com.documentflow.reconciliation.matching.MatchMethod;
import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.MappedSuperclass;
import java.util.UUID;

/**
 * Um vínculo entre dois registros. Os automáticos são refeitos a cada importação; os que um usuário
 * criou ou desfez ficam como ele deixou.
 */
@MappedSuperclass
public abstract class Link extends TenantEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "match_method", nullable = false, length = 20)
    private MatchMethod matchMethod;

    /** Desfeito por um usuário: a linha fica para o automático não recriar o par. */
    @Column(nullable = false)
    private boolean rejected;

    @Column(name = "decided_by")
    private UUID decidedBy;

    protected Link() {
    }

    protected Link(UUID organizationId, MatchMethod matchMethod) {
        super(organizationId);
        this.matchMethod = matchMethod;
    }

    public void confirm(UUID userId) {
        this.matchMethod = MatchMethod.MANUAL;
        this.rejected = false;
        this.decidedBy = userId;
    }

    public void reject(UUID userId) {
        this.rejected = true;
        this.decidedBy = userId;
    }

    /** Ativo e criado por um usuário. */
    public boolean isManual() {
        return !rejected && matchMethod == MatchMethod.MANUAL;
    }

    /** Ativo e criado pelo sistema: só estes o automático pode trocar ou apagar. */
    public boolean isAutomatic() {
        return !rejected && matchMethod != MatchMethod.MANUAL;
    }

    public boolean isRejected() {
        return rejected;
    }

    public MatchMethod getMatchMethod() {
        return matchMethod;
    }

    public UUID getDecidedBy() {
        return decidedBy;
    }
}
