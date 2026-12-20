package com.documentflow.reconciliation.application;

import com.documentflow.processing.Job;
import com.documentflow.processing.JobHandler;
import com.documentflow.processing.JobType;
import com.documentflow.processing.PermanentJobFailure;
import com.documentflow.reconciliation.domain.ReconciliationRun;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Os dois trabalhos da conferência: vincular o que um documento importado trouxe (o job tem documento) e
 * executar a conferência pedida (o job não tem). A falha daqui não muda a situação do documento: os
 * registros já estão gravados, e reprocessá-lo vincula e confere de novo.
 */
@Component
class RelinkJobHandler implements JobHandler {

    private static final Logger log = LoggerFactory.getLogger(RelinkJobHandler.class);

    private final Linker linker;
    private final ConferenceRequests requests;
    private final ConferenceRunner conference;

    RelinkJobHandler(Linker linker, ConferenceRequests requests, ConferenceRunner conference) {
        this.linker = linker;
        this.requests = requests;
        this.conference = conference;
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
        if (job.documentId() == null) {
            return conference::runPending;
        }
        return () -> {
            linker.relinkImported(job.documentId());
            requests.request(ReconciliationRun.Trigger.IMPORT);
        };
    }

    @Override
    public void retrying(Job job, String reason) {
        log.info("Job de conferência {} será tentado de novo", job.id());
        if (job.documentId() != null) {
            // a conferência não espera a nova tentativa
            requests.request(ReconciliationRun.Trigger.IMPORT);
        }
    }

    @Override
    public void rejected(Job job, PermanentJobFailure failure) {
        log.warn("Job de conferência {} recusado: {}", job.id(), failure.code());
        giveUp(job);
    }

    @Override
    public void exhausted(Job job, String reason) {
        log.warn("Job de conferência {} desistiu depois das tentativas; reprocesse o documento ou peça outra"
                + " conferência", job.id());
        giveUp(job);
    }

    private void giveUp(Job job) {
        if (job.documentId() == null) {
            conference.failPending();
        } else {
            // a conferência pode estar esperando por esta vinculação, que não vai mais acontecer
            requests.request(ReconciliationRun.Trigger.IMPORT);
        }
    }
}
