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
}
