package com.documentflow.records;

import java.util.UUID;

/**
 * Um documento foi importado e os registros dele mudaram ou foram confirmados. Publicado na mesma
 * transação, para quem vincula criar o job dele junto.
 */
public record RecordsImported(UUID organizationId, UUID documentId) {
}
