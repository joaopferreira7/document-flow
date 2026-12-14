package com.documentflow.iam.domain;

import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Refresh token opaco, guardado como hash. Cada uso gera outro da mesma família e revoga o anterior.
 * Se um token já revogado aparecer de novo, alguém o copiou: a família inteira é revogada.
 */
@Entity
@Table(name = "refresh_token")
public class RefreshToken extends TenantEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "family_id", nullable = false, updatable = false)
    private UUID familyId;

    @Column(name = "token_hash", nullable = false, length = 64, updatable = false)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "replaced_by_id")
    private UUID replacedById;

    protected RefreshToken() {
    }

    public RefreshToken(UUID organizationId, UUID userId, UUID familyId, String tokenHash, Instant expiresAt) {
        super(organizationId);
        this.userId = userId;
        this.familyId = familyId;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    /** Já foi trocado por outro: reaparecer significa que alguém guardou uma cópia. */
    public boolean wasRotated() {
        return replacedById != null;
    }

    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getFamilyId() {
        return familyId;
    }
}
