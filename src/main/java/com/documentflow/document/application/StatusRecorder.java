package com.documentflow.document.application;

import com.documentflow.document.domain.Document;
import com.documentflow.document.domain.DocumentStatus;
import com.documentflow.document.domain.StatusChange;
import com.documentflow.document.persistence.StatusChangeRepository;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Toda mudança de estado passa aqui: confere a transição e grava o histórico. */
@Component
public class StatusRecorder {

    private final StatusChangeRepository history;
    private final Clock clock;

    StatusRecorder(StatusChangeRepository history, Clock clock) {
        this.history = history;
        this.clock = clock;
    }

    /** @param actorUserId nulo quando quem muda é o processamento */
    public void move(Document document, DocumentStatus next, String reason, UUID actorUserId) {
        DocumentStatus previous = document.getStatus();
        document.moveTo(next, reason);
        record(document, previous, reason, actorUserId);
    }

    public void record(Document document, DocumentStatus previous, String reason, UUID actorUserId) {
        history.save(new StatusChange(document.getOrganizationId(), document.getId(), previous, document.getStatus(),
                reason, actorUserId, clock.instant()));
    }
}
