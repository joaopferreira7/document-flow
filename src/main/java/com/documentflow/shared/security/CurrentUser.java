package com.documentflow.shared.security;

import com.documentflow.shared.error.ApiException;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Quem está chamando, segundo o token de acesso: usuário, organização ativa e perfil. */
public record CurrentUser(UUID userId, UUID organizationId, String role) {

    public static CurrentUser get() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwt) {
            return new CurrentUser(
                    UUID.fromString(jwt.getToken().getSubject()),
                    UUID.fromString(jwt.getToken().getClaimAsString("org")),
                    jwt.getToken().getClaimAsString("role"));
        }
        throw ApiException.unauthorized("Autenticação necessária.");
    }

    /** Usuário do token, se houver; usado pela auditoria em rotas públicas. */
    public static UUID userIdOrNull() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth instanceof JwtAuthenticationToken jwt ? UUID.fromString(jwt.getToken().getSubject()) : null;
    }
}
