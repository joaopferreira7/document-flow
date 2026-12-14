package com.documentflow.iam.persistence;

import com.documentflow.iam.domain.AccountStatus;
import com.documentflow.iam.domain.Membership;
import com.documentflow.iam.domain.Role;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/**
 * Consultas comuns são filtradas pelo @TenantId.
 * As marcadas "escopo de sistema" atravessam organizações e filtram explicitamente.
 */
public interface MembershipRepository extends JpaRepository<Membership, UUID> {

    /** Escopo de sistema: todas as organizações ativas do usuário, da mais antiga para a mais nova. */
    @Query("""
            select new com.documentflow.iam.persistence.UserOrganization(o.id, o.name, m.role)
            from Membership m join Organization o on o.id = m.organizationId
            where m.userId = :userId and m.status = com.documentflow.iam.domain.AccountStatus.ACTIVE
              and o.status = com.documentflow.iam.domain.Organization.Status.ACTIVE
            order by m.createdAt
            """)
    List<UserOrganization> findActiveOrganizationsOf(UUID userId);

    /** Escopo de sistema: filtra a organização explicitamente. */
    Optional<Membership> findByOrganizationIdAndUserId(UUID organizationId, UUID userId);

    @Query(value = """
            select new com.documentflow.iam.persistence.MemberView(m.id, u.id, u.email, u.fullName, m.role, m.status)
            from Membership m join AppUser u on u.id = m.userId
            order by u.fullName, m.id
            """, countQuery = "select count(m) from Membership m")
    Page<MemberView> listMembers(Pageable pageable);

    @Query("""
            select new com.documentflow.iam.persistence.MemberView(m.id, u.id, u.email, u.fullName, m.role, m.status)
            from Membership m join AppUser u on u.id = m.userId
            where m.id = :id
            """)
    Optional<MemberView> findView(UUID id);

    @Query("""
            select count(m) > 0 from Membership m join AppUser u on u.id = m.userId
            where lower(u.email) = lower(:email) and m.status = com.documentflow.iam.domain.AccountStatus.ACTIVE
            """)
    boolean existsActiveMemberWithEmail(String email);

    /** Trava os OWNERs ativos: duas remoções simultâneas não deixam a organização sem dono. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Membership> findByRoleAndStatus(Role role, AccountStatus status);
}
