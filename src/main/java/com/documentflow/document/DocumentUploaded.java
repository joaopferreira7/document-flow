package com.documentflow.document;

import java.util.UUID;

/** Publicado dentro da transação do upload: quem precisa processar o arquivo reage na mesma transação. */
public record DocumentUploaded(UUID organizationId, UUID documentId) {
}
