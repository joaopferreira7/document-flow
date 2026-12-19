package com.documentflow.records.web;

import com.documentflow.records.application.InvoiceDetails;
import com.documentflow.records.application.InvoiceQueries;
import com.documentflow.records.application.InvoiceView;
import com.documentflow.records.domain.InvoiceStatus;
import com.documentflow.shared.error.ApiException;
import com.documentflow.shared.security.Authz;
import com.documentflow.shared.taxid.AccessKey;
import com.documentflow.shared.web.PageResponse;
import com.documentflow.shared.web.Period;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Só leitura: a nota é criada pela importação do XML. */
@RestController
@RequestMapping("/api/v1/invoices")
class InvoiceController {

    private final InvoiceQueries invoices;

    InvoiceController(InvoiceQueries invoices) {
        this.invoices = invoices;
    }

    /** {@code from} e {@code to} são dias de emissão. */
    @GetMapping
    @PreAuthorize(Authz.ANY_MEMBER)
    PageResponse<InvoiceView> list(
            @RequestParam(required = false) InvoiceStatus status,
            @RequestParam(required = false) UUID companyId,
            @RequestParam(required = false) UUID supplierId,
            @RequestParam(required = false) Integer number,
            @RequestParam(required = false) String accessKey,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @PageableDefault(size = 20) Pageable pageable) {
        return invoices.list(new InvoiceQueries.Filter(status, companyId, supplierId, number, parse(accessKey),
                new Period(from, to)), pageable);
    }

    @GetMapping("/{id}")
    @PreAuthorize(Authz.ANY_MEMBER)
    InvoiceDetails get(@PathVariable UUID id) {
        return invoices.get(id);
    }

    /** Todos os arquivos enviados com esta nota, inclusive os reenvios com conteúdo diferente. */
    @GetMapping("/{id}/sources")
    @PreAuthorize(Authz.ANY_MEMBER)
    PageResponse<InvoiceQueries.InvoiceSourceView> sources(@PathVariable UUID id,
            @PageableDefault(size = 20) Pageable pageable) {
        return invoices.sources(id, pageable);
    }

    /** Chave digitada errada é 400, e não uma lista vazia que parece "nota não enviada". */
    private static AccessKey parse(String accessKey) {
        if (accessKey == null || accessKey.isBlank()) {
            return null;
        }
        try {
            return AccessKey.parse(accessKey);
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Chave de acesso inválida.");
        }
    }
}
