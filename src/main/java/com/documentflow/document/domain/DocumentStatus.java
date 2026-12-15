package com.documentflow.document.domain;

/** Ciclo de vida do arquivo (docs/ARCHITECTURE.md, seção 7). */
public enum DocumentStatus {
    QUEUED, PROCESSING, PROCESSED, REJECTED, FAILED;

    public boolean canMoveTo(DocumentStatus next) {
        return switch (this) {
            case QUEUED -> next == PROCESSING;
            case PROCESSING -> next == PROCESSED || next == QUEUED || next == REJECTED || next == FAILED;
            case PROCESSED, REJECTED, FAILED -> next == QUEUED;
        };
    }
}
