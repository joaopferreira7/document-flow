package com.documentflow.document;

import java.util.UUID;

/** Alguém pediu para processar o documento de novo; publicado na mesma transação da mudança de estado. */
public record DocumentReprocessRequested(UUID organizationId, UUID documentId) {
}
