package com.documentflow.shared.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import java.util.UUID;
import org.hibernate.annotations.TenantId;

/**
 * Entidade que pertence a uma organização.
 * O Hibernate filtra toda consulta JPA pela organização do contexto e recusa gravar
 * uma entidade cuja organização seja diferente dela (ver {@code TenantContext}).
 */
@MappedSuperclass
public abstract class TenantEntity extends BaseEntity {

    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    protected TenantEntity() {
    }

    protected TenantEntity(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }
}
