package com.documentflow.reconciliation.application;

import com.documentflow.processing.Job;
import com.documentflow.processing.JobHandler;
import com.documentflow.processing.JobType;
import com.documentflow.processing.PermanentJobFailure;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Vincula o que um documento importado trouxe. A falha daqui não muda a situação do documento: os
 * registros já estão gravados, e reprocessá-lo vincula de novo.
 */
@Component
class RelinkJobHandler implements JobHandler {

    private static final Logger log = LoggerFactory.getLogger(RelinkJobHandler.class);

    private final Linker linker;

    RelinkJobHandler(Linker linker) {
        this.linker = linker;
    }

    @Override
    public JobType type() {
        return JobType.RECONCILIATION;
    }

    @Override
    public void started(Job job) {
    }

    /** Tudo o que ela lê muda com as decisões dos usuários: a leitura fica junto da gravação, com a trava. */
    @Override
    public Runnable run(Job job) {
        return () -> linker.relinkImported(job.documentId());
    }

    @Override
    public void retrying(Job job, String reason) {
        log.info("Vinculação do documento {} será tentada de novo", job.documentId());
    }

    @Override
    public void rejected(Job job, PermanentJobFailure failure) {
        log.warn("Vinculação do documento {} recusada: {}", job.documentId(), failure.code());
    }

    @Override
    public void exhausted(Job job, String reason) {
        log.warn("Vinculação do documento {} desistiu depois das tentativas; reprocesse o documento",
                job.documentId());
    }
}
