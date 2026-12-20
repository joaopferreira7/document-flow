package com.documentflow.processing.worker;

import com.documentflow.processing.Job;
import com.documentflow.processing.JobHandler;
import com.documentflow.processing.JobType;
import com.documentflow.processing.PermanentJobFailure;
import com.documentflow.processing.store.JobStore;
import com.documentflow.processing.store.JobStore.Claim;
import com.documentflow.shared.logging.CorrelationIdFilter;
import com.documentflow.shared.logging.OrganizationMdcFilter;
import com.documentflow.shared.tenant.TenantContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Assume um job, chama o handler e registra o desfecho. "Nunca aplicado duas vezes" vem de três
 * coisas: a posse é um {@code UPDATE} condicional; o desfecho só é gravado por quem ainda é dono; e o
 * efeito do handler é confirmado na mesma transação que encerra o job.
 */
@Service
public class JobWorker {

    private static final Logger log = LoggerFactory.getLogger(JobWorker.class);

    /** Espera antes da 2ª, 3ª, 4ª e 5ª tentativas (RF-041). */
    private static final List<Duration> BACKOFF = List.of(
            Duration.ofSeconds(30), Duration.ofMinutes(2), Duration.ofMinutes(10), Duration.ofHours(1));
    private static final String RETRY_REASON = "Falha temporária no processamento; nova tentativa agendada.";
    private static final String EXHAUSTED_REASON = "As tentativas de processamento acabaram. Reprocesse o documento.";

    private final JobStore store;
    private final Map<JobType, JobHandler> handlers;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Duration timeout;

    JobWorker(JobStore store, List<JobHandler> handlers, TransactionTemplate tx, Clock clock,
            @Value("${documentflow.processing.job-timeout:5m}") Duration timeout) {
        this.store = store;
        this.handlers = handlers.stream().collect(Collectors.toMap(JobHandler::type, Function.identity()));
        this.tx = tx;
        this.clock = clock;
        this.timeout = timeout;
    }

    /** Chamado a cada mensagem. Nunca lança: o que der errado fica registrado no job ou é recuperado depois. */
    public void execute(UUID jobId) {
        try {
            // a mensagem só traz o id: descobrir de quem é o job atravessa organizações
            TenantContext.callAsSystem(() -> store.organizationOf(jobId))
                    .ifPresent(organizationId -> inContext(organizationId, jobId, () -> run(jobId)));
        } catch (RuntimeException e) {
            // o job continua PENDING (o relay avisa de novo) ou RUNNING (a recuperação devolve)
            log.error("Não foi possível executar o job {}", jobId, e);
        }
    }

    /** Devolve à fila os jobs presos por um worker que sumiu (RF-044). */
    public int recoverStuck() {
        Instant limit = clock.instant().minus(timeout);
        int recovered = 0;
        for (UUID jobId : TenantContext.callAsSystem(() -> store.stuck(limit, 50))) {
            UUID organizationId = TenantContext.callAsSystem(() -> store.organizationOf(jobId)).orElseThrow();
            boolean[] done = {false};
            try {
                inContext(organizationId, jobId, () -> tx.executeWithoutResult(status ->
                        store.lockStuck(jobId, limit).ifPresent(claim -> {
                            log.warn("Job {} preso na tentativa {}: recuperando", jobId, claim.job().attempt());
                            transientFailure(handler(claim.job().type()), claim, "TIMEOUT",
                                    "O worker não concluiu o job no tempo limite");
                            done[0] = true;
                        })));
            } catch (RuntimeException e) {
                log.error("Não foi possível recuperar o job {}", jobId, e);
                continue;
            }
            recovered += done[0] ? 1 : 0;
        }
        return recovered;
    }

    private void run(UUID jobId) {
        String token = UUID.randomUUID().toString();
        Claim claim = tx.execute(status -> {
            Claim claimed = store.claim(jobId, token, clock.instant()).orElse(null);
            if (claimed != null) {
                handler(claimed.job().type()).started(claimed.job());
            }
            return claimed;
        });
        if (claim == null) {
            log.debug("Job {} não está disponível; mensagem ignorada", jobId);
            return;
        }
        Job job = claim.job();
        JobHandler handler = handler(job.type());
        if (claim.correlationId() != null) {
            MDC.put(CorrelationIdFilter.MDC_KEY, claim.correlationId());
        }
        try {
            Runnable apply = handler.run(job);
            ifStillOwner(claim, () -> {
                apply.run();
                store.finish(job.id(), "SUCCEEDED", null, null, clock.instant());
            });
        } catch (PermanentJobFailure e) {
            log.info("Job {} recusado: {}", job.id(), e.code());
            ifStillOwner(claim, () -> {
                store.finish(job.id(), "FAILED", e.code(), e.getMessage(), clock.instant());
                handler.rejected(job, e);
            });
        } catch (Exception e) {
            // só o tipo da exceção: a mensagem pode repetir conteúdo do documento
            log.warn("Job {} falhou na tentativa {}: {}", job.id(), job.attempt(), e.getClass().getName());
            log.debug("Falha do job {}", job.id(), e);
            ifStillOwner(claim, () -> transientFailure(handler, claim, "UNEXPECTED", e.getClass().getSimpleName()));
        }
    }

    private void ifStillOwner(Claim claim, Runnable outcome) {
        tx.executeWithoutResult(status -> {
            if (store.lockIfOwned(claim.job().id(), claim.token())) {
                outcome.run();
            } else {
                log.warn("Job {} não é mais desta execução; resultado descartado", claim.job().id());
            }
        });
    }

    private void transientFailure(JobHandler handler, Claim claim, String code, String message) {
        Job job = claim.job();
        Instant now = clock.instant();
        if (job.attempt() >= claim.maxAttempts()) {
            store.finish(job.id(), "DEAD", code, message, now);
            handler.exhausted(job, EXHAUSTED_REASON);
        } else {
            Duration wait = BACKOFF.get(Math.min(job.attempt(), BACKOFF.size()) - 1);
            store.reschedule(job.id(), now.plus(wait), code, message, now);
            handler.retrying(job, RETRY_REASON);
        }
    }

    private JobHandler handler(JobType type) {
        JobHandler handler = handlers.get(type);
        if (handler == null) {
            throw new IllegalStateException("Sem handler para jobs do tipo " + type);
        }
        return handler;
    }

    /** Organização no contexto (antes de abrir a transação) e identificadores nos logs (RNF-13). */
    private void inContext(UUID organizationId, UUID jobId, Runnable work) {
        MDC.put(OrganizationMdcFilter.MDC_KEY, organizationId.toString());
        MDC.put("jobId", jobId.toString());
        try {
            TenantContext.callAs(organizationId, () -> {
                work.run();
                return null;
            });
        } finally {
            MDC.remove(OrganizationMdcFilter.MDC_KEY);
            MDC.remove("jobId");
            MDC.remove(CorrelationIdFilter.MDC_KEY);
        }
    }
}
