package com.documentflow.iam.application;

import com.documentflow.iam.domain.Membership;
import com.documentflow.iam.domain.Role;
import com.documentflow.iam.persistence.MembershipRepository;
import com.documentflow.shared.error.ApiException;
import com.documentflow.shared.security.CurrentUser;
import java.util.EnumSet;
import org.springframework.stereotype.Component;

/**
 * Quem está agindo, conferido no banco. O token diz o perfil de quando foi emitido; para mexer em
 * membros e convites isso não basta, senão um ADMIN recém-desativado usaria o token ainda válido
 * para se reativar. Precisa rodar dentro de uma transação da organização do token.
 */
@Component
class ActingMember {

    private static final EnumSet<Role> MANAGERS = EnumSet.of(Role.OWNER, Role.ADMIN);

    private final MembershipRepository memberships;

    ActingMember(MembershipRepository memberships) {
        this.memberships = memberships;
    }

    /** Vínculo ativo de quem chama, com perfil OWNER ou ADMIN no banco. */
    Membership requireManager() {
        CurrentUser me = CurrentUser.get();
        Membership membership = memberships.findByOrganizationIdAndUserId(me.organizationId(), me.userId())
                .filter(Membership::isActive)
                .orElseThrow(() -> ApiException.forbidden("Acesso negado."));
        if (!MANAGERS.contains(membership.getRole())) {
            throw ApiException.forbidden("Acesso negado.");
        }
        return membership;
    }
}
