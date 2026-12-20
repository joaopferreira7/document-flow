package com.documentflow.reconciliation.application;

import com.documentflow.processing.JobQueue;
import com.documentflow.processing.JobType;
import com.documentflow.reconciliation.domain.ReconciliationRun;
import com.documentflow.records.RecordsImported;
import com.documentflow.records.RecordsLookup;
import com.documentflow.registry.ItemCodeChanged;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** O que faz os vínculos serem revistos. Os eventos chegam na transação de quem os publicou. */
@Component
class LinkingEvents {

    private final JobQueue queue;
    private final Linker linker;
    private final RecordsLookup records;

    private final ConferenceRequests requests;

    LinkingEvents(JobQueue queue, Linker linker, RecordsLookup records, ConferenceRequests requests) {
        this.requests = requests;
        this.queue = queue;
        this.linker = linker;
        this.records = records;
    }

    /** Em outro job: o arquivo pode ser grande, e a importação não depende da vinculação para valer. */
    @EventListener
    void on(RecordsImported event) {
        queue.enqueue(event.organizationId(), JobType.RECONCILIATION, event.documentId(), null);
    }

    /** Na hora: quem mudou o de-para vê o resultado na resposta seguinte. */
    @EventListener
    void on(ItemCodeChanged event) {
        linker.lock();
        linker.relinkInvoices(records.invoiceIdsOfSupplierCode(event.supplierId(), event.supplierCode()));
        requests.request(ReconciliationRun.Trigger.CHANGE);
    }
}
