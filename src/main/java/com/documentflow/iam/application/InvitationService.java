package com.documentflow.iam.application;

import com.documentflow.audit.AuditLog;
import com.documentflow.iam.domain.Invitation;
import com.documentflow.iam.domain.Membership;
import com.documentflow.iam.domain.Role;
import com.documentflow.iam.persistence.InvitationRepository;
import com.documentflow.iam.persistence.MembershipRepository;
import com.documentflow.shared.error.ApiException;
import com.documentflow.shared.web.PageResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Convites da organização do token (RF-004). Sem e-mail no MVP: o administrador repassa o link. */
@Service
public class InvitationService {

    static final Duration VALIDITY = Duration.ofDays(7);

    private final InvitationRepository invitations;
    private final MembershipRepository memberships;
    private final TokenService tokens;
    private final ActingMember actingMember;
    private final AuditLog audit;
    private final Clock clock;

    InvitationService(InvitationRepository invitations, MembershipRepository memberships, TokenService tokens,
            ActingMember actingMember, AuditLog audit, Clock clock) {
        this.invitations = invitations;
        this.actingMember = actingMember;
        this.memberships = memberships;
        this.tokens = tokens;
        this.audit = audit;
        this.clock = clock;
    }

    public record InvitationView(UUID id, String email, Role role, Instant expiresAt, Instant acceptedAt) {
        static InvitationView of(Invitation i) {
            return new InvitationView(i.getId(), i.getEmail(), i.getRole(), i.getExpiresAt(), i.getAcceptedAt());
        }
    }

    /** O token só aparece aqui; no banco fica o hash. */
    public record CreatedInvitation(UUID id, String email, Role role, Instant expiresAt, String token) {
    }

    @Transactional
    public CreatedInvitation create(String email, Role role) {
        Membership me = actingMember.requireManager();
        if (role == Role.OWNER && me.getRole() != Role.OWNER) {
            throw ApiException.forbidden("Só um OWNER pode convidar outro OWNER.");
        }
        if (memberships.existsActiveMemberWithEmail(email)) {
            throw ApiException.conflict("Esta pessoa já é membro ativo da organização.");
        }
        String token = tokens.newOpaqueToken();
        Invitation invitation = invitations.save(new Invitation(me.getOrganizationId(), email, role,
                TokenService.hash(token), clock.instant().plus(VALIDITY), me.getUserId()));
        audit.record("INVITATION_CREATED", "invitation", invitation.getId(), Map.of("role", role.name()));
        return new CreatedInvitation(invitation.getId(), invitation.getEmail(), role, invitation.getExpiresAt(), token);
    }

    @Transactional(readOnly = true)
    public PageResponse<InvitationView> list(Pageable pageable) {
        return PageResponse.of(invitations.findAllByOrderByCreatedAtDesc(pageable), InvitationView::of);
    }
}
