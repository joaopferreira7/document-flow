package com.documentflow.audit;

import com.documentflow.shared.persistence.Ids;
import com.documentflow.shared.security.CurrentUser;
import com.documentflow.shared.tenant.TenantContext;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Registra ações sensíveis. Somente inserção: o usuário de aplicação não pode alterar nem apagar
 * linhas desta tabela (V4). Nunca grave senha, token ou conteúdo de documento em {@code metadata}.
 */
// @Repository (e não @Service) porque o flush abaixo pode violar uma restrição do banco, e só assim
// o Spring traduz a exceção do Hibernate para DataIntegrityViolationException (409, não 500).
@Repository
public class AuditLog {

    private final JdbcTemplate jdbc;
    private final EntityManager entityManager;
    private final Clock clock;

    AuditLog(JdbcTemplate jdbc, EntityManager entityManager, Clock clock) {
        this.jdbc = jdbc;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    /** Usa a organização e o usuário do contexto atual. */
    public void record(String action, String entityType, UUID entityId, Map<String, String> metadata) {
        record(TenantContext.currentOrganization(), CurrentUser.userIdOrNull(), action, entityType, entityId, metadata);
    }

    public void record(UUID organizationId, UUID actorUserId, String action, String entityType, UUID entityId,
            Map<String, String> metadata) {
        // A linha referencia organização e usuário que podem ter sido criados nesta transação
        // e ainda estar só na memória do Hibernate: grava antes o que estiver pendente.
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            entityManager.flush();
        }
        jdbc.update("""
                INSERT INTO audit_log (id, organization_id, actor_user_id, action, entity_type, entity_id,
                                       metadata, ip_address, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?)
                """,
                Ids.newId(), organizationId, actorUserId, action, entityType, entityId,
                toJson(metadata), clientIp(), Timestamp.from(clock.instant()));
    }

    private static String toJson(Map<String, String> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return "{}";
        }
        return metadata.entrySet().stream()
                .map(e -> quote(e.getKey()) + ":" + quote(e.getValue()))
                .collect(Collectors.joining(",", "{", "}"));
    }

    private static String quote(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : String.valueOf(value).toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }

    private static String clientIp() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs
                ? attrs.getRequest().getRemoteAddr()
                : null;
    }
}
