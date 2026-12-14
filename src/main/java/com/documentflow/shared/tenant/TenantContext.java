package com.documentflow.shared.tenant;

import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * De onde vem a organização atual:
 * <ol>
 *   <li>um escopo explícito aberto com {@link #callAs} ou {@link #callAsSystem} (worker, login, convite);</li>
 *   <li>senão, a claim {@code org} do token de acesso. Nunca de um parâmetro do request;</li>
 *   <li>senão, {@link #NONE}: uma organização que não existe, então as consultas não devolvem nada.</li>
 * </ol>
 * {@link #SYSTEM} desliga o filtro e só é usado por fluxos que precisam atravessar organizações.
 */
public final class TenantContext {

    /** Sem organização: o filtro continua ligado e não encontra nada (falha fechada). */
    public static final UUID NONE = new UUID(0L, 0L);
    /** Acesso entre organizações, apenas em escopo explícito. */
    public static final UUID SYSTEM = new UUID(-1L, -1L);

    private static final ThreadLocal<UUID> OVERRIDE = new ThreadLocal<>();

    private TenantContext() {
    }

    public static UUID current() {
        UUID explicit = OVERRIDE.get();
        if (explicit != null) {
            return explicit;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwt && jwt.getToken().getClaimAsString("org") != null) {
            return UUID.fromString(jwt.getToken().getClaimAsString("org"));
        }
        return NONE;
    }

    /** Organização real do contexto, ou {@code null} se não houver (útil para auditoria e logs). */
    public static UUID currentOrganization() {
        UUID id = current();
        return NONE.equals(id) || SYSTEM.equals(id) ? null : id;
    }

    public static <T> T callAs(UUID organizationId, Supplier<T> work) {
        UUID previous = OVERRIDE.get();
        OVERRIDE.set(organizationId);
        try {
            return work.get();
        } finally {
            if (previous == null) {
                OVERRIDE.remove();
            } else {
                OVERRIDE.set(previous);
            }
        }
    }

    public static <T> T callAsSystem(Supplier<T> work) {
        return callAs(SYSTEM, work);
    }
}
