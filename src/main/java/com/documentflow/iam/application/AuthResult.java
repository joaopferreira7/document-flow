package com.documentflow.iam.application;

import com.documentflow.iam.domain.Role;
import java.util.List;
import java.util.UUID;

/** Resposta de cadastro, login, refresh, troca de organização e aceite de convite. */
public record AuthResult(String accessToken, String tokenType, long expiresIn, String refreshToken,
        OrganizationSummary organization, List<OrganizationSummary> organizations) {

    public record OrganizationSummary(UUID id, String name, Role role) {
    }

    /** Para o navegador, que recebe o refresh token num cookie. */
    public AuthResult withoutRefreshToken() {
        return new AuthResult(accessToken, tokenType, expiresIn, null, organization, organizations);
    }

    static AuthResult of(TokenService.IssuedTokens tokens, OrganizationSummary active,
            List<OrganizationSummary> all) {
        return new AuthResult(tokens.accessToken(), "Bearer", tokens.expiresIn(), tokens.refreshToken(), active, all);
    }
}
