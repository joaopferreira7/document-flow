package com.documentflow.processing;

import java.util.UUID;

/** O que um {@link JobHandler} precisa saber do job que está executando. */
public record Job(UUID id, UUID organizationId, JobType type, UUID documentId, UUID companyId, int attempt) {
}
