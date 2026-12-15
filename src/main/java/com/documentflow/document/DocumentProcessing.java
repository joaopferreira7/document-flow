package com.documentflow.document;

import com.documentflow.document.application.StatusRecorder;
import com.documentflow.document.domain.Document;
import com.documentflow.document.domain.DocumentStatus;
import com.documentflow.document.persistence.DocumentRepository;
import com.documentflow.document.storage.FileStorage;
import java.io.IOException;
import java.io.InputStream;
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
    private final StatusRecorder status;
    private final FileStorage storage;

    DocumentProcessing(DocumentRepository documents, StatusRecorder status, FileStorage storage) {
        this.documents = documents;
        this.status = status;
        this.storage = storage;
    }

    /** O que foi registrado no envio, para conferir o arquivo antes de ler. */
    public record StoredFile(DocumentType type, long sizeBytes, String sha256, String storageKey) {
    }

    @Transactional(readOnly = true)
    public StoredFile describe(UUID documentId) {
        Document d = find(documentId);
        return new StoredFile(d.getType(), d.getSizeBytes(), d.getSha256(), d.getStorageKey());
    }

    public InputStream open(StoredFile file) throws IOException {
        return storage.open(file.storageKey());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void started(UUID documentId) {
        move(documentId, DocumentStatus.PROCESSING, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void processed(UUID documentId) {
        move(documentId, DocumentStatus.PROCESSED, null);
    }

    /** Falha passageira: volta para a fila. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requeued(UUID documentId, String reason) {
        move(documentId, DocumentStatus.QUEUED, reason);
    }

    /** O conteúdo não serve; reenviar o mesmo arquivo não adianta. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void rejected(UUID documentId, String reason) {
        move(documentId, DocumentStatus.REJECTED, reason);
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
