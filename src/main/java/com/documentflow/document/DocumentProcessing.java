package com.documentflow.document;

import com.documentflow.document.application.StatusRecorder;
import com.documentflow.document.domain.Document;
import com.documentflow.document.domain.DocumentStatus;
import com.documentflow.document.domain.RecordedIssue;
import com.documentflow.document.persistence.DocumentRepository;
import com.documentflow.document.persistence.RecordedIssueRepository;
import com.documentflow.document.storage.FileStorage;
import com.documentflow.shared.taxid.AccessKey;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * O que o processamento pode fazer com um documento. As mudanças de estado exigem uma transação já
 * aberta: elas são confirmadas junto com o job, ou nenhuma das duas.
 */
@Service
public class DocumentProcessing {

    private final DocumentRepository documents;
    private final RecordedIssueRepository issues;
    private final StatusRecorder status;
    private final FileStorage storage;

    DocumentProcessing(DocumentRepository documents, RecordedIssueRepository issues, StatusRecorder status,
            FileStorage storage) {
        this.documents = documents;
        this.issues = issues;
        this.status = status;
        this.storage = storage;
    }

    /** O que foi registrado no envio, para conferir o arquivo antes de ler. */
    public record StoredFile(DocumentType type, long sizeBytes, String sha256, String storageKey,
            UUID uploadedBy, Instant uploadedAt) {
    }

    /**
     * O que a leitura descobriu sobre o arquivo.
     *
     * @param companyId nulo quando ainda não dá para saber de qual empresa é (cancelamento sem a nota)
     *                  ou quando o arquivo é de várias (CSV)
     * @param accessKey nula no CSV, que não é de uma nota só
     */
    public record Extraction(UUID companyId, AccessKey accessKey, String extractorVersion) {
    }

    @Transactional(readOnly = true)
    public StoredFile describe(UUID documentId) {
        Document d = find(documentId);
        return new StoredFile(d.getType(), d.getSizeBytes(), d.getSha256(), d.getStorageKey(), d.getUploadedBy(),
                d.getCreatedAt());
    }

    public InputStream open(StoredFile file) throws IOException {
        return storage.open(file.storageKey());
    }

    /** Começa do zero: os problemas do processamento anterior deixam de valer. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void started(UUID documentId) {
        move(documentId, DocumentStatus.PROCESSING, null);
        issues.deleteByDocumentId(documentId);
    }

    /** Para os tipos que ainda não são lidos (PDF): o arquivo está íntegro e nada foi extraído. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void processed(UUID documentId) {
        move(documentId, DocumentStatus.PROCESSED, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void processed(UUID documentId, Extraction extraction) {
        AccessKey accessKey = extraction.accessKey();
        find(documentId).describeContent(extraction.companyId(), accessKey == null ? null : accessKey.value(),
                extraction.extractorVersion());
        move(documentId, DocumentStatus.PROCESSED, null);
    }

    /** A empresa de um documento já processado só foi conhecida agora. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void assignCompany(UUID documentId, UUID companyId) {
        find(documentId).assignCompany(companyId);
    }

    /** Falha passageira: volta para a fila. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requeued(UUID documentId, String reason) {
        move(documentId, DocumentStatus.QUEUED, reason);
    }

    /**
     * O conteúdo não serve; reenviar o mesmo arquivo não adianta.
     *
     * @param reason resumo de até 500 caracteres
     * @param found  todos os problemas, na ordem em que devem aparecer
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void rejected(UUID documentId, String reason, List<DocumentIssue> found) {
        move(documentId, DocumentStatus.REJECTED, reason);
        UUID organizationId = find(documentId).getOrganizationId();
        List<RecordedIssue> rows = new ArrayList<>();
        for (DocumentIssue issue : found) {
            rows.add(new RecordedIssue(organizationId, documentId, rows.size() + 1, issue));
        }
        issues.saveAll(rows);
    }

    /** As tentativas acabaram; um reprocessamento pode resolver. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void failed(UUID documentId, String reason) {
        move(documentId, DocumentStatus.FAILED, reason);
    }

    private void move(UUID documentId, DocumentStatus next, String reason) {
        status.move(find(documentId), next, reason, null);
    }

    private Document find(UUID id) {
        return documents.findById(id)
                .orElseThrow(() -> new IllegalStateException("Documento " + id + " não encontrado"));
    }
}
