package com.documentflow.document;

import com.documentflow.document.domain.Document;
import com.documentflow.document.persistence.DocumentRepository;
import com.documentflow.shared.taxid.AccessKey;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Os DANFEs da organização atual cuja chave já foi lida. A situação do documento não entra no filtro: um
 * PDF na fila para ser lido de novo continua valendo, e reprocessar não apaga o que o usuário já tratou.
 */
@Service
@Transactional(readOnly = true)
public class DanfeLookup {

    public record Danfe(UUID documentId, String accessKey, Instant uploadedAt) {
    }

    private final DocumentRepository documents;

    DanfeLookup(DocumentRepository documents) {
        this.documents = documents;
    }

    public List<Danfe> all() {
        return documents.findByTypeAndRelatedAccessKeyNotNull(DocumentType.DANFE_PDF).stream()
                .map(d -> new Danfe(d.getId(), d.getRelatedAccessKey(), d.getCreatedAt()))
                .toList();
    }

    public List<UUID> documentsOf(AccessKey accessKey) {
        return documents.findByTypeAndRelatedAccessKey(DocumentType.DANFE_PDF, accessKey.value()).stream()
                .map(Document::getId)
                .toList();
    }

    /** Fora do contexto de uma organização, as que têm algum DANFE; dentro, só a atual. */
    public List<UUID> organizations() {
        return documents.findOrganizationIdsWithAccessKey(DocumentType.DANFE_PDF);
    }
}
