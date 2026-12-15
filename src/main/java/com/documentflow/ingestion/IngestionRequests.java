package com.documentflow.ingestion;

import com.documentflow.document.DocumentReprocessRequested;
import com.documentflow.document.DocumentUploaded;
import com.documentflow.processing.JobQueue;
import com.documentflow.processing.JobType;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Ouve de forma síncrona: o job nasce na mesma transação do documento, ou nenhum dos dois. */
@Component
class IngestionRequests {

    private final JobQueue queue;

    IngestionRequests(JobQueue queue) {
        this.queue = queue;
    }

    @EventListener
    void on(DocumentUploaded event) {
        enqueue(event.organizationId(), event.documentId());
    }

    @EventListener
    void on(DocumentReprocessRequested event) {
        enqueue(event.organizationId(), event.documentId());
    }

    private void enqueue(UUID organizationId, UUID documentId) {
        queue.enqueue(organizationId, JobType.INGESTION, documentId, null);
    }
}
