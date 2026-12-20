package com.documentflow.reconciliation.application;

import com.documentflow.reconciliation.domain.FindingAction;
import com.documentflow.reconciliation.domain.FindingEvent;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Uma divergência com o que já aconteceu com ela, do mais antigo para o mais novo. */
public record FindingHistory(FindingView finding, List<FindingEventView> events) {

    /** @param actorUserId nulo quando foi a conferência */
    public record FindingEventView(FindingAction action, UUID actorUserId, String comment, Instant occurredAt) {

        static FindingEventView of(FindingEvent e) {
            return new FindingEventView(e.getAction(), e.getActorUserId(), e.getComment(), e.getOccurredAt());
        }
    }
}
