/**
 * Jobs, relay para o RabbitMQ, tentativas e recuperação. Não conhece ingestão nem conferência:
 * só chama o {@link com.documentflow.processing.JobHandler} do tipo do job.
 * Responsabilidades e dependências em docs/ARCHITECTURE.md, seções 4 e 8.
 */
package com.documentflow.processing;
