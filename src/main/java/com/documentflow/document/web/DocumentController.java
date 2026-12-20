package com.documentflow.document.web;

import com.documentflow.document.application.DocumentService;
import com.documentflow.document.application.DocumentView;
import com.documentflow.document.domain.DocumentStatus;
import com.documentflow.document.DocumentIssue;
import com.documentflow.document.DocumentType;
import com.documentflow.shared.security.Authz;
import com.documentflow.shared.web.PageResponse;
import com.documentflow.shared.web.Period;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/documents")
class DocumentController {

    private final DocumentService documents;

    DocumentController(DocumentService documents) {
        this.documents = documents;
    }

    /** 202: o arquivo foi aceito e guardado; o processamento acontece depois. */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(Authz.OPERATOR)
    ResponseEntity<DocumentView> upload(@RequestPart("file") MultipartFile file,
            @RequestParam(required = false) DocumentType type) {
        DocumentView document = documents.upload(file, type);
        return ResponseEntity.accepted().location(URI.create("/api/v1/documents/" + document.id())).body(document);
    }

    @GetMapping
    @PreAuthorize(Authz.ANY_MEMBER)
    PageResponse<DocumentView> list(
            @RequestParam(required = false) DocumentStatus status,
            @RequestParam(required = false) DocumentType type,
            @RequestParam(required = false) UUID companyId,
            @RequestParam(required = false) String accessKey,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @PageableDefault(size = 20) Pageable pageable) {
        return documents.list(new DocumentService.Filter(status, type, companyId, accessKey,
                new Period(from, to)), pageable);
    }

    @GetMapping("/{id}")
    @PreAuthorize(Authz.ANY_MEMBER)
    DocumentView get(@PathVariable UUID id) {
        return documents.get(id);
    }

    @GetMapping("/{id}/history")
    @PreAuthorize(Authz.ANY_MEMBER)
    PageResponse<DocumentService.StatusChangeView> history(@PathVariable UUID id,
            @PageableDefault(size = 20) Pageable pageable) {
        return documents.history(id, pageable);
    }

    /** Todos os problemas que fizeram o documento ser rejeitado; o {@code statusReason} traz só o resumo. */
    @GetMapping("/{id}/issues")
    @PreAuthorize(Authz.ANY_MEMBER)
    PageResponse<DocumentIssue> issues(@PathVariable UUID id, @PageableDefault(size = 20) Pageable pageable) {
        return documents.issues(id, pageable);
    }

    /** 202: o documento voltou para a fila. */
    @PostMapping("/{id}/reprocess")
    @PreAuthorize(Authz.OPERATOR)
    ResponseEntity<DocumentView> reprocess(@PathVariable UUID id) {
        return ResponseEntity.accepted().body(documents.reprocess(id));
    }

    /** Sempre como anexo: o navegador não abre o conteúdo enviado por terceiros. */
    @GetMapping("/{id}/content")
    @PreAuthorize(Authz.ANY_MEMBER)
    ResponseEntity<Resource> content(@PathVariable UUID id) {
        DocumentService.Content content = documents.download(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(content.filename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(content.contentType()))
                .contentLength(content.size())
                .body(new InputStreamResource(content.stream()));
    }
}
