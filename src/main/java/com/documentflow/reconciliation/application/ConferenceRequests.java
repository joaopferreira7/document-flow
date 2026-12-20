package com.documentflow.reconciliation.application;

import com.documentflow.processing.JobQueue;
import com.documentflow.processing.JobType;
import com.documentflow.reconciliation.domain.ReconciliationRun;
import com.documentflow.reconciliation.persistence.ReconciliationRunRepository;
import com.documentflow.shared.security.CurrentUser;
import com.documentflow.shared.tenant.TenantContext;
import java.time.Clock;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pede uma conferência, na mesma transação do que a motivou. Os pedidos se juntam numa execução só
 * enquanto há uma esperando. Cada pedido tem o seu job: o primeiro que puder executar faz a conferência, e
 * os outros não acham o que fazer. Assim nenhuma execução fica sem job.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class ConferenceRequests {

    private final Linker linker;
    private final ReconciliationRunRepository runs;
    private final JobQueue queue;
    private final Clock clock;

    ConferenceRequests(Linker linker, ReconciliationRunRepository runs, JobQueue queue, Clock clock) {
        this.linker = linker;
        this.runs = runs;
        this.queue = queue;
        this.clock = clock;
    }

    /** @return a conferência que vai atender o pedido */
    ReconciliationRun request(ReconciliationRun.Trigger trigger) {
        // a conferência executa sob a mesma trava: a que está esperando ainda vai ler o que mudou aqui
        linker.lock();
        ReconciliationRun run = runs.findByStatus(ReconciliationRun.Status.PENDING)
                .orElseGet(() -> runs.saveAndFlush(new ReconciliationRun(TenantContext.current(), trigger,
                        CurrentUser.userIdOrNull(), clock.instant())));
        queue.enqueue(TenantContext.current(), JobType.RECONCILIATION, null, null);
        return run;
    }
}
