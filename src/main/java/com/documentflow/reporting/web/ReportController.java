package com.documentflow.reporting.web;

import com.documentflow.reconciliation.domain.FindingStatus;
import com.documentflow.reconciliation.rules.RuleCode;
import com.documentflow.reconciliation.rules.Severity;
import com.documentflow.reporting.application.ReportService;
import com.documentflow.shared.security.Authz;
import com.documentflow.shared.web.Period;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Relatórios das divergências. Os dois aceitam os mesmos filtros; sem {@code status}, valem as pendentes.
 * {@code from} e {@code to} são o dia em que a divergência foi aberta.
 */
@RestController
@RequestMapping("/api/v1/reports")
@PreAuthorize(Authz.ANY_MEMBER)
class ReportController {

    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final ReportService reports;

    ReportController(ReportService reports) {
        this.reports = reports;
    }

    @GetMapping("/summary")
    ReportService.Summary summary(
            @RequestParam(required = false) Set<FindingStatus> status,
            @RequestParam(required = false) Severity severity,
            @RequestParam(required = false) RuleCode ruleCode,
            @RequestParam(required = false) UUID companyId,
            @RequestParam(required = false) UUID supplierId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.summary(new ReportService.Filter(status, severity, ruleCode, companyId, supplierId,
                new Period(from, to)));
    }

    @GetMapping("/findings.csv")
    ResponseEntity<byte[]> export(
            @RequestParam(required = false) Set<FindingStatus> status,
            @RequestParam(required = false) Severity severity,
            @RequestParam(required = false) RuleCode ruleCode,
            @RequestParam(required = false) UUID companyId,
            @RequestParam(required = false) UUID supplierId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        byte[] csv = reports.export(new ReportService.Filter(status, severity, ruleCode, companyId, supplierId,
                new Period(from, to)));
        return ResponseEntity.ok()
                .contentType(CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("divergencias.csv").build().toString())
                .body(csv);
    }
}
