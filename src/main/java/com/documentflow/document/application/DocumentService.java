package com.documentflow.document.application;

import com.documentflow.audit.AuditLog;
import com.documentflow.document.DocumentIssue;
import com.documentflow.document.DocumentReprocessRequested;
import com.documentflow.document.DocumentUploaded;
import com.documentflow.document.domain.Document;
import com.documentflow.document.domain.DocumentStatus;
import com.documentflow.document.domain.RecordedIssue;
import com.documentflow.document.DocumentType;
import com.documentflow.document.persistence.DocumentRepository;
import com.documentflow.document.persistence.RecordedIssueRepository;
import com.documentflow.document.persistence.StatusChangeRepository;
import com.documentflow.document.storage.FileStorage;
import com.documentflow.document.storage.FileTooLargeException;
import com.documentflow.document.storage.StagedFile;
import com.documentflow.shared.error.ApiException;
import com.documentflow.shared.persistence.Ids;
import com.documentflow.shared.security.CurrentUser;
import com.documentflow.shared.web.PageResponse;
import com.documentflow.shared.web.Period;
import jakarta.persistence.criteria.Predicate;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/** Envio, consulta e download de documentos da organização do token. */
@Service
public class DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);

    private final DocumentRepository documents;
    private final StatusChangeRepository history;
    private final RecordedIssueRepository issues;
    private final StatusRecorder statusRecorder;
    private final FileStorage storage;
    private final FileInspector inspector;
    private final ClamAvScanner antivirus;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;

    DocumentService(DocumentRepository documents, StatusChangeRepository history, RecordedIssueRepository issues,
            StatusRecorder statusRecorder, FileStorage storage, FileInspector inspector, ClamAvScanner antivirus, AuditLog audit,
            ApplicationEventPublisher events, TransactionTemplate tx) {
        this.documents = documents;
        this.history = history;
        this.issues = issues;
        this.statusRecorder = statusRecorder;
        this.storage = storage;
        this.inspector = inspector;
        this.antivirus = antivirus;
        this.audit = audit;
        this.events = events;
        this.tx = tx;
    }

    public record Filter(DocumentStatus status, DocumentType type, UUID companyId, String accessKey,
            Period period) {
    }

    public record StatusChangeView(DocumentStatus fromStatus, DocumentStatus toStatus, String reason,
            UUID actorUserId, Instant occurredAt) {
    }

    public record Content(InputStream stream, String filename, String contentType, long size) {
    }

    /**
     * Valida, guarda o arquivo e registra o documento em {@code QUEUED}. A mesma sequência de bytes só
     * entra uma vez por organização (RF-012).
     *
     * <p>Sem transação aqui: a leitura do arquivo acontece fora do banco, e a gravação é desfeita se
     * o registro falhar.
     */
    public DocumentView upload(MultipartFile file, DocumentType csvKind) {
        CurrentUser me = CurrentUser.get();
        String filename = FileNames.validate(file.getOriginalFilename());
        try (InputStream content = file.getInputStream();
             StagedFile staged = storage.stage(content, FileInspector.MAX_BYTES)) {
            FileInspector.Inspection inspection = inspector.inspect(staged.path(), filename, csvKind);
            refuseInfected(staged.path());
            refuseDuplicate(staged.sha256());

            String key = me.organizationId() + "/" + Ids.newId();
            storage.commit(staged, key);
            boolean saved = false;
            try {
                DocumentView view = save(new Document(me.organizationId(), me.userId(), inspection.type(), filename,
                        inspection.contentType(), staged.size(), staged.sha256(), key));
                saved = true;
                return view;
            } catch (DataIntegrityViolationException e) {
                // outra requisição gravou o mesmo conteúdo um instante antes
                refuseDuplicate(staged.sha256());
                throw e;
            } finally {
                if (!saved) {
                    storage.delete(key);
                }
            }
        } catch (FileTooLargeException e) {
            throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "O arquivo passa do limite de 10 MB.");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private DocumentView save(Document document) {
        return tx.execute(status -> {
            documents.save(document);
            statusRecorder.record(document, null, null, document.getUploadedBy());
            audit.record("DOCUMENT_UPLOADED", "document", document.getId(),
                    Map.of("type", document.getType().name(), "sizeBytes", String.valueOf(document.getSizeBytes())));
            events.publishEvent(new DocumentUploaded(document.getOrganizationId(), document.getId()));
            return DocumentView.of(document);
        });
    }

    /**
     * UC-06: volta o documento para a fila. Falhas e rejeitados podem ser reenviados por quem envia;
     * um já processado, só por OWNER ou ADMIN. Dois pedidos simultâneos: um deles recebe 409.
     */
    @Transactional
    public DocumentView reprocess(UUID id) {
        CurrentUser me = CurrentUser.get();
        Document document = find(id);
        if (document.getStatus() == DocumentStatus.PROCESSED && !"OWNER".equals(me.role())
                && !"ADMIN".equals(me.role())) {
            throw ApiException.forbidden("Só OWNER ou ADMIN reprocessa um documento já processado.");
        }
        if (!document.getStatus().canMoveTo(DocumentStatus.QUEUED) || document.getStatus() == DocumentStatus.PROCESSING) {
            throw ApiException.conflict("O documento já está na fila ou em processamento.");
        }
        statusRecorder.move(document, DocumentStatus.QUEUED, "Reprocessamento solicitado.", me.userId());
        audit.record("DOCUMENT_REPROCESS_REQUESTED", "document", document.getId(), Map.of());
        events.publishEvent(new DocumentReprocessRequested(document.getOrganizationId(), document.getId()));
        return DocumentView.of(document);
    }

    /** Antes de guardar: o que o antivírus acusa, ou não conseguiu conferir, não entra. */
    private void refuseInfected(Path file) {
        Optional<String> found;
        try {
            found = antivirus.findSignature(file);
        } catch (AntivirusUnavailableException e) {
            log.error("Envio recusado: o antivírus não respondeu", e);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Não foi possível conferir o arquivo agora. Tente de novo em instantes.");
        }
        found.ifPresent(signature -> {
            tx.executeWithoutResult(status -> audit.record("MALWARE_REJECTED", "document", null,
                    Map.of("signature", signature)));
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "O arquivo foi recusado pelo antivírus.");
        });
    }

    private void refuseDuplicate(String sha256) {
        documents.findBySha256(sha256).ifPresent(existing -> {
            throw ApiException.conflict("Este arquivo já foi enviado.").with("documentId", existing.getId());
        });
    }

    @Transactional(readOnly = true)
    public PageResponse<DocumentView> list(Filter filter, Pageable pageable) {
        // ordem fixa; o desempate por id mantém a paginação estável
        Pageable page = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        return PageResponse.of(documents.findAll(matching(filter), page), DocumentView::of);
    }

    @Transactional(readOnly = true)
    public DocumentView get(UUID id) {
        return DocumentView.of(find(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<StatusChangeView> history(UUID id, Pageable pageable) {
        find(id);
        Pageable page = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by("seq"));
        return PageResponse.of(history.findByDocumentId(id, page), c -> new StatusChangeView(c.getFromStatus(),
                c.getToStatus(), c.getReason(), c.getActorUserId(), c.getOccurredAt()));
    }

    /** Por que o documento foi rejeitado, item a item (RF-026). Vazio se ele não foi rejeitado pelo conteúdo. */
    @Transactional(readOnly = true)
    public PageResponse<DocumentIssue> issues(UUID id, Pageable pageable) {
        find(id);
        return PageResponse.of(issues.findByDocumentIdOrderBySeq(id,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize())), RecordedIssue::toIssue);
    }

    /** Download do original; fica na auditoria (RF-052). */
    @Transactional
    public Content download(UUID id) {
        Document document = find(id);
        try {
            InputStream stream = storage.open(document.getStorageKey());
            audit.record("DOCUMENT_DOWNLOADED", "document", document.getId(), Map.of());
            return new Content(stream, document.getOriginalFilename(), document.getContentType(),
                    document.getSizeBytes());
        } catch (IOException e) {
            log.error("Arquivo do documento {} não pôde ser lido", document.getId(), e);
            throw new UncheckedIOException(e);
        }
    }

    private Document find(UUID id) {
        return documents.findById(id).orElseThrow(() -> ApiException.notFound("Documento não encontrado."));
    }

    private static Specification<Document> matching(Filter f) {
        return (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            if (f.status() != null) {
                where.add(cb.equal(root.get("status"), f.status()));
            }
            if (f.type() != null) {
                where.add(cb.equal(root.get("type"), f.type()));
            }
            if (f.companyId() != null) {
                where.add(cb.equal(root.get("companyId"), f.companyId()));
            }
            if (f.accessKey() != null) {
                where.add(cb.equal(root.get("relatedAccessKey"), f.accessKey()));
            }
            if (f.period().start() != null) {
                where.add(cb.greaterThanOrEqualTo(root.get("createdAt"), f.period().start()));
            }
            if (f.period().end() != null) {
                where.add(cb.lessThan(root.get("createdAt"), f.period().end()));
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
    }
}
