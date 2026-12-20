package com.documentflow.ingestion.web;

import com.documentflow.document.DocumentType;
import com.documentflow.ingestion.parser.csv.CsvTemplate;
import com.documentflow.shared.error.ApiException;
import com.documentflow.shared.security.Authz;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Os modelos para preencher: só o cabeçalho, como a importação o espera. */
@RestController
@RequestMapping("/api/v1/csv-templates")
class CsvTemplateController {

    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    @GetMapping("/{type}")
    @PreAuthorize(Authz.ANY_MEMBER)
    ResponseEntity<byte[]> download(@PathVariable DocumentType type) {
        CsvTemplate template = Arrays.stream(CsvTemplate.values())
                .filter(t -> t.type() == type)
                .findFirst()
                .orElseThrow(() -> ApiException.notFound("Não há modelo CSV para este tipo."));
        // o BOM faz a planilha abrir o arquivo em UTF-8
        byte[] content = ("\uFEFF" + String.join(";", template.columns()) + "\r\n").getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(template.filename()).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(content);
    }
}
