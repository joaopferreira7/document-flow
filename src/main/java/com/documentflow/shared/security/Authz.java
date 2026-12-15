package com.documentflow.shared.security;

/**
 * Expressões de {@code @PreAuthorize}. Todo endpoint declara uma delas; um teste garante isso.
 * A matriz completa está em docs/REQUIREMENTS.md, seção 1.1.
 */
public final class Authz {

    /** Rotas públicas: cadastro, login, refresh, logout e aceite de convite. */
    public static final String PUBLIC = "permitAll()";
    /** Leitura: qualquer membro ativo, inclusive VIEWER. */
    public static final String ANY_MEMBER = "hasAnyRole('OWNER', 'ADMIN', 'ANALYST', 'VIEWER')";
    /** Enviar documentos e tratar divergências: todos menos VIEWER. */
    public static final String OPERATOR = "hasAnyRole('OWNER', 'ADMIN', 'ANALYST')";
    /** Usuários, convites, empresas e regras. */
    public static final String MANAGER = "hasAnyRole('OWNER', 'ADMIN')";

    private Authz() {
    }
}
