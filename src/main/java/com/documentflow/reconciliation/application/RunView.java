package com.documentflow.reconciliation.application;

import com.documentflow.reconciliation.domain.ReconciliationRun;
import java.time.Instant;
import java.util.UUID;

/** Uma conferência pedida. {@code finishedAt} nulo: ainda não executou. */
public record RunView(UUID id, ReconciliationRun.Trigger trigger, ReconciliationRun.Status status,
        Instant requestedAt, Instant finishedAt, int openedCount, int reopenedCount, int resolvedCount) {

    static RunView of(ReconciliationRun r) {
        return new RunView(r.getId(), r.getTrigger(), r.getStatus(), r.getRequestedAt(), r.getFinishedAt(),
                r.getOpenedCount(), r.getReopenedCount(), r.getResolvedCount());
    }
}
