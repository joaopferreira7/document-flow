package com.documentflow.iam.domain;

import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Convite de uso único. Só o hash do token fica no banco; o token aparece uma vez, na criação. */
@Entity
@Table(name = "invitation")
public class Invitation extends TenantEntity {

    @Column(nullable = false, length = 254)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;

    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "accepted_at")
    private Instant acceptedAt;

    @Column(name = "invited_by", nullable = false, updatable = false)
    private UUID invitedBy;

    protected Invitation() {
    }

    public Invitation(UUID organizationId, String email, Role role, String tokenHash, Instant expiresAt,
            UUID invitedBy) {
        super(organizationId);
        this.email = AppUser.normalizeEmail(email);
        this.role = role;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
        this.invitedBy = invitedBy;
    }

    public boolean isUsable(Instant now) {
        return acceptedAt == null && expiresAt.isAfter(now);
    }

    public void accept(Instant now) {
        acceptedAt = now;
    }

    public String getEmail() {
        return email;
    }

    public Role getRole() {
        return role;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getAcceptedAt() {
        return acceptedAt;
    }
}
