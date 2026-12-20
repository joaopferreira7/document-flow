package com.documentflow.processing.store;

import com.documentflow.processing.Job;
import com.documentflow.processing.JobType;
import jakarta.persistence.EntityManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Acesso à tabela {@code processing_job}. É SQL direto porque a posse depende de
 * {@code UPDATE ... WHERE status} e de {@code FOR UPDATE SKIP LOCKED}. Não há filtro automático de
 * organização aqui: quem chama passa o id de um job que ele próprio obteve desta tabela.
 * Os instantes vêm da aplicação, nunca de {@code now()} do banco.
 */
@Repository
public class JobStore {

    /** Um job assumido; {@code token} identifica esta posse e nenhuma outra. */
    public record Claim(Job job, int maxAttempts, String correlationId, String token) {
    }

    private final JdbcClient jdbc;
    private final EntityManager entityManager;

    JobStore(JdbcClient jdbc, EntityManager entityManager) {
        this.jdbc = jdbc;
        this.entityManager = entityManager;
    }

    public void insert(UUID id, UUID organizationId, JobType type, UUID documentId, UUID companyId,
            int maxAttempts, String correlationId, Instant now) {
        // o documento pode estar só na memória do Hibernate, e o job aponta para ele
        entityManager.flush();
        jdbc.sql("""
                INSERT INTO processing_job (id, organization_id, job_type, document_id, company_id, status,
                    attempts, max_attempts, next_attempt_at, correlation_id, created_at, updated_at)
                VALUES (:id, :org, :type, :document, :company, 'PENDING', 0, :max, :now, :correlation, :now, :now)
                """)
                .param("id", id).param("org", organizationId).param("type", type.name())
                .param("document", documentId).param("company", companyId).param("max", maxAttempts)
                .param("correlation", correlationId).param("now", at(now))
                .update();
    }

    /** Se há job de um documento que ainda não passou pela primeira tentativa. */
    public boolean awaitingFirstAttempt(UUID organizationId, JobType type) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM processing_job
                    WHERE organization_id = :org AND job_type = :type AND document_id IS NOT NULL
                        AND (status = 'PENDING' AND attempts = 0 OR status = 'RUNNING' AND attempts = 1))
                """)
                .param("org", organizationId).param("type", type.name()).query(Boolean.class).single();
    }

    /** Se há job sem documento esperando ou em execução. */
    public boolean unfinishedWithoutDocument(UUID organizationId, JobType type) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM processing_job
                    WHERE organization_id = :org AND job_type = :type AND document_id IS NULL
                        AND status IN ('PENDING', 'RUNNING'))
                """)
                .param("org", organizationId).param("type", type.name()).query(Boolean.class).single();
    }

    public Optional<UUID> organizationOf(UUID jobId) {
        return jdbc.sql("SELECT organization_id FROM processing_job WHERE id = :id")
                .param("id", jobId).query(UUID.class).optional();
    }

    /** Vazio se o job não está esperando ou ainda não venceu: mensagem repetida ou adiantada. */
    public Optional<Claim> claim(UUID jobId, String token, Instant now) {
        return jdbc.sql("""
                UPDATE processing_job
                SET status = 'RUNNING', attempts = attempts + 1, locked_by = :token, locked_at = :now,
                    updated_at = :now
                WHERE id = :id AND status = 'PENDING' AND next_attempt_at <= :now
                RETURNING *
                """)
                .param("id", jobId).param("token", token).param("now", at(now))
                .query(JobStore::claimOf).optional();
    }

    /** Trava o job se a posse ainda for desta execução. */
    public boolean lockIfOwned(UUID jobId, String token) {
        return jdbc.sql("""
                SELECT id FROM processing_job
                WHERE id = :id AND status = 'RUNNING' AND locked_by = :token
                FOR UPDATE
                """)
                .param("id", jobId).param("token", token).query(UUID.class).optional().isPresent();
    }

    public List<UUID> stuck(Instant lockedBefore, int limit) {
        return jdbc.sql("""
                SELECT id FROM processing_job
                WHERE status = 'RUNNING' AND locked_at < :before
                ORDER BY locked_at LIMIT :limit
                """)
                .param("before", at(lockedBefore)).param("limit", limit).query(UUID.class).list();
    }

    /** Trava um job preso; vazio se outro processo já cuidou dele. */
    public Optional<Claim> lockStuck(UUID jobId, Instant lockedBefore) {
        return jdbc.sql("""
                SELECT * FROM processing_job
                WHERE id = :id AND status = 'RUNNING' AND locked_at < :before
                FOR UPDATE SKIP LOCKED
                """)
                .param("id", jobId).param("before", at(lockedBefore)).query(JobStore::claimOf).optional();
    }

    /** Encerra em {@code SUCCEEDED}, {@code FAILED} ou {@code DEAD}. */
    public void finish(UUID jobId, String status, String errorCode, String errorMessage, Instant now) {
        jdbc.sql("""
                UPDATE processing_job
                SET status = :status, finished_at = :now, updated_at = :now, locked_by = NULL, locked_at = NULL,
                    last_error_code = :code, last_error_message = :message
                WHERE id = :id
                """)
                .param("id", jobId).param("status", status).param("now", at(now))
                .param("code", errorCode).param("message", truncate(errorMessage))
                .update();
    }

    public void reschedule(UUID jobId, Instant nextAttempt, String errorCode, String errorMessage, Instant now) {
        jdbc.sql("""
                UPDATE processing_job
                SET status = 'PENDING', next_attempt_at = :next, dispatched_at = NULL, locked_by = NULL,
                    locked_at = NULL, last_error_code = :code, last_error_message = :message, updated_at = :now
                WHERE id = :id
                """)
                .param("id", jobId).param("next", at(nextAttempt)).param("now", at(now))
                .param("code", errorCode).param("message", truncate(errorMessage))
                .update();
    }

    /** Jobs vencidos ainda não avisados à fila, ou avisados há tempo demais. Trava as linhas. */
    public List<UUID> lockDue(Instant now, Instant dispatchedBefore, int limit) {
        return jdbc.sql("""
                SELECT id FROM processing_job
                WHERE status = 'PENDING' AND next_attempt_at <= :now
                    AND (dispatched_at IS NULL OR dispatched_at < :stale)
                ORDER BY next_attempt_at LIMIT :limit
                FOR UPDATE SKIP LOCKED
                """)
                .param("now", at(now)).param("stale", at(dispatchedBefore)).param("limit", limit)
                .query(UUID.class).list();
    }

    public void markDispatched(UUID jobId, Instant now) {
        jdbc.sql("UPDATE processing_job SET dispatched_at = :now WHERE id = :id")
                .param("id", jobId).param("now", at(now)).update();
    }

    public long count(String status) {
        return jdbc.sql("SELECT count(*) FROM processing_job WHERE status = :status")
                .param("status", status).query(Long.class).single();
    }

    public Optional<Instant> oldestPending() {
        return jdbc.sql("""
                SELECT created_at FROM processing_job WHERE status = 'PENDING' ORDER BY created_at LIMIT 1
                """)
                .query((rs, row) -> rs.getTimestamp("created_at")).optional().map(Timestamp::toInstant);
    }

    private static Claim claimOf(ResultSet rs, int row) throws SQLException {
        Job job = new Job(rs.getObject("id", UUID.class), rs.getObject("organization_id", UUID.class),
                JobType.valueOf(rs.getString("job_type")), rs.getObject("document_id", UUID.class),
                rs.getObject("company_id", UUID.class), rs.getInt("attempts"));
        return new Claim(job, rs.getInt("max_attempts"), rs.getString("correlation_id"), rs.getString("locked_by"));
    }

    private static OffsetDateTime at(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static String truncate(String message) {
        return message == null || message.length() <= 500 ? message : message.substring(0, 500);
    }
}
