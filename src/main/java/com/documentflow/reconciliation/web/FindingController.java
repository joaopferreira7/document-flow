package com.documentflow.reconciliation.web;

import com.documentflow.reconciliation.application.FindingHistory;
import com.documentflow.reconciliation.application.FindingService;
import com.documentflow.reconciliation.application.FindingView;
import com.documentflow.reconciliation.domain.FindingStatus;
import com.documentflow.reconciliation.rules.RuleCode;
import com.documentflow.reconciliation.rules.Severity;
import com.documentflow.shared.security.Authz;
import com.documentflow.shared.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Divergências. Quem as cria é a conferência; o usuário as reconhece ou descarta. */
@RestController
@RequestMapping("/api/v1/findings")
class FindingController {

    /** @param version a versão lida: se a divergência mudou desde então, a resposta é 409 */
    record AcknowledgeRequest(@NotNull Long version, @Size(max = 500) String comment) {
    }

    /** Descartar exige justificativa (RF-036). */
    record DismissRequest(@NotNull Long version, @NotBlank @Size(max = 500) String comment) {
    }

    private final FindingService findings;

    FindingController(FindingService findings) {
        this.findings = findings;
    }

    @GetMapping
    @PreAuthorize(Authz.ANY_MEMBER)
    PageResponse<FindingView> list(
            @RequestParam(required = false) FindingStatus status,
            @RequestParam(required = false) Severity severity,
            @RequestParam(required = false) RuleCode ruleCode,
            @RequestParam(required = false) UUID companyId,
            @RequestParam(required = false) UUID invoiceId,
            @RequestParam(required = false) UUID purchaseOrderId,
            @RequestParam(required = false) UUID paymentId,
            @PageableDefault(size = 20) Pageable pageable) {
        return findings.list(new FindingService.Filter(status, severity, ruleCode, companyId, invoiceId,
                purchaseOrderId, paymentId), pageable);
    }

    @GetMapping("/{id}")
    @PreAuthorize(Authz.ANY_MEMBER)
    FindingHistory get(@PathVariable UUID id) {
        return findings.get(id);
    }

    @PostMapping("/{id}/acknowledge")
    @PreAuthorize(Authz.OPERATOR)
    FindingView acknowledge(@PathVariable UUID id, @Valid @RequestBody AcknowledgeRequest request) {
        return findings.acknowledge(id, request.version(), request.comment());
    }

    @PostMapping("/{id}/dismiss")
    @PreAuthorize(Authz.OPERATOR)
    FindingView dismiss(@PathVariable UUID id, @Valid @RequestBody DismissRequest request) {
        return findings.dismiss(id, request.version(), request.comment());
    }
}
