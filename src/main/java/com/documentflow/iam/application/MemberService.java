package com.documentflow.iam.application;

import com.documentflow.audit.AuditLog;
import com.documentflow.iam.domain.AccountStatus;
import com.documentflow.iam.domain.Membership;
import com.documentflow.iam.domain.Role;
import com.documentflow.iam.persistence.MemberView;
import com.documentflow.iam.persistence.MembershipRepository;
import com.documentflow.iam.persistence.RefreshTokenRepository;
import com.documentflow.shared.error.ApiException;
import com.documentflow.shared.web.PageResponse;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Membros da organização do token (RF-006). */
@Service
public class MemberService {

    private final MembershipRepository memberships;
    private final RefreshTokenRepository refreshTokens;
    private final ActingMember actingMember;
    private final AuditLog audit;
    private final Clock clock;

    MemberService(MembershipRepository memberships, RefreshTokenRepository refreshTokens, ActingMember actingMember,
            AuditLog audit, Clock clock) {
        this.memberships = memberships;
        this.actingMember = actingMember;
        this.refreshTokens = refreshTokens;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<MemberView> list(Pageable pageable) {
        // a consulta já ordena por nome; um sort do cliente entraria no JPQL e quebraria com campo desconhecido
        return PageResponse.of(memberships.listMembers(
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize())));
    }

    /**
     * Muda perfil e/ou situação. Só um OWNER concede o perfil OWNER ou mexe em outro OWNER, e a
     * organização nunca fica sem um OWNER ativo. Desativar revoga os refresh tokens do membro;
     * mudar o perfil vale a partir do próximo token.
     */
    @Transactional
    public MemberView update(UUID membershipId, Role newRole, AccountStatus newStatus) {
        Membership me = actingMember.requireManager();
        Membership member = memberships.findById(membershipId)
                .orElseThrow(() -> ApiException.notFound("Membro não encontrado."));
        boolean touchesOwner = member.getRole() == Role.OWNER || newRole == Role.OWNER;
        if (touchesOwner && me.getRole() != Role.OWNER) {
            throw ApiException.forbidden("Só um OWNER pode conceder o perfil OWNER ou alterar outro OWNER.");
        }
        boolean losesOwner = member.isActiveOwner()
                && ((newRole != null && newRole != Role.OWNER) || newStatus == AccountStatus.DISABLED);
        if (losesOwner && memberships.findByRoleAndStatus(Role.OWNER, AccountStatus.ACTIVE).size() <= 1) {
            throw ApiException.conflict("A organização precisa de pelo menos um OWNER ativo.");
        }

        Map<String, String> changes = new LinkedHashMap<>();
        if (newRole != null && newRole != member.getRole()) {
            changes.put("role", member.getRole() + "->" + newRole);
            member.changeRole(newRole);
        }
        if (newStatus != null && newStatus != member.getStatus()) {
            changes.put("status", member.getStatus() + "->" + newStatus);
            member.changeStatus(newStatus);
            if (newStatus == AccountStatus.DISABLED) {
                refreshTokens.revokeAllOf(member.getOrganizationId(), member.getUserId(), clock.instant());
            }
        }
        if (!changes.isEmpty()) {
            audit.record("MEMBER_UPDATED", "membership", member.getId(), changes);
        }
        memberships.flush();
        return memberships.findView(member.getId()).orElseThrow();
    }
}
