package com.documentflow.iam.domain;

import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.UUID;

/** Vínculo de um usuário com uma organização, com o perfil que ele tem nela. */
@Entity
@Table(name = "membership")
public class Membership extends TenantEntity {

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AccountStatus status;

    @Version
    private long version;

    protected Membership() {
    }

    public Membership(UUID organizationId, UUID userId, Role role) {
        super(organizationId);
        this.userId = userId;
        this.role = role;
        this.status = AccountStatus.ACTIVE;
    }

    public boolean isActive() {
        return status == AccountStatus.ACTIVE;
    }

    public boolean isActiveOwner() {
        return isActive() && role == Role.OWNER;
    }

    public void changeRole(Role role) {
        this.role = role;
    }

    public void changeStatus(AccountStatus status) {
        this.status = status;
    }

    public UUID getUserId() {
        return userId;
    }

    public Role getRole() {
        return role;
    }

    public AccountStatus getStatus() {
        return status;
    }
}
