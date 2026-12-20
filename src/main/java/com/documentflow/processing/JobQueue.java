package com.documentflow.processing;

import com.documentflow.processing.store.JobStore;
import com.documentflow.shared.logging.CorrelationIdFilter;
import com.documentflow.shared.persistence.Ids;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Porta de entrada da fila: cria o job na mesma transação do que o motivou. */
@Service
public class JobQueue {

    private static final int MAX_ATTEMPTS = 5;

    private final JobStore store;
    private final Clock clock;

    JobQueue(JobStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(UUID organizationId, JobType type, UUID documentId, UUID companyId) {
        store.insert(Ids.newId(), organizationId, type, documentId, companyId, MAX_ATTEMPTS,
                CorrelationIdFilter.current(), clock.instant());
    }

    /**
     * Se algum documento da organização ainda espera a primeira tentativa do seu job deste tipo. Job que
     * já falhou uma vez não conta: ele pode demorar horas.
     */
    public boolean awaitingFirstAttempt(UUID organizationId, JobType type) {
        return store.awaitingFirstAttempt(organizationId, type);
    }

    /** Se ainda há job deste tipo, sem documento, que vai executar. */
    public boolean hasUnfinishedWithoutDocument(UUID organizationId, JobType type) {
        return store.unfinishedWithoutDocument(organizationId, type);
    }
}
