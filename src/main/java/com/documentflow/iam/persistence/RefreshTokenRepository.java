package com.documentflow.iam.persistence;

import com.documentflow.iam.domain.RefreshToken;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    /** Escopo de sistema: o refresh chega sem token de acesso válido. */
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /** Só troca se ninguém trocou antes; 0 linhas significa uso repetido do mesmo token. */
    @Modifying
    @Query("""
            update RefreshToken t set t.revokedAt = :now, t.replacedById = :next
            where t.id = :id and t.revokedAt is null
            """)
    int rotate(UUID id, UUID next, Instant now);

    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now where t.familyId = :familyId and t.revokedAt is null")
    int revokeFamily(UUID familyId, Instant now);

    @Modifying
    @Query("""
            update RefreshToken t set t.revokedAt = :now
            where t.organizationId = :organizationId and t.userId = :userId and t.revokedAt is null
            """)
    int revokeAllOf(UUID organizationId, UUID userId, Instant now);
}
