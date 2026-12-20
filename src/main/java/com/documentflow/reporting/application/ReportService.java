package com.documentflow.reporting.application;

import com.documentflow.audit.AuditLog;
import com.documentflow.reconciliation.FindingReport;
import com.documentflow.reconciliation.domain.FindingStatus;
import com.documentflow.reconciliation.rules.RuleCode;
import com.documentflow.reconciliation.rules.Severity;
import com.documentflow.records.RecordsLookup;
import com.documentflow.records.RecordsLookup.Reference;
import com.documentflow.records.RecordsLookup.References;
import com.documentflow.registry.CompanyService;
import com.documentflow.registry.CompanyView;
import com.documentflow.registry.SupplierService;
import com.documentflow.registry.SupplierView;
import com.documentflow.shared.web.Period;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Resumo e exportação das divergências (RF-050 e RF-051). */
@Service
public class ReportService {

    private static final ZoneId BRAZIL = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final int BATCH = 1000;
    /** O que ainda pede atenção; é o padrão dos relatórios. */
    private static final Set<FindingStatus> PENDING = Set.of(FindingStatus.OPEN, FindingStatus.ACKNOWLEDGED);
    private static final List<String> HEADER = List.of("gravidade", "regra", "situacao", "empresa_cnpj",
            "fornecedor_cnpj", "fornecedor", "nota", "pedido", "pagamento", "esperado", "encontrado", "detalhes",
            "aberta_em", "atualizada_em", "id");

    /** Nulo ou vazio não filtra, fora {@code statuses}, que vale as pendentes. */
    public record Filter(Set<FindingStatus> statuses, Severity severity, RuleCode ruleCode, UUID companyId,
            UUID supplierId, Period period) {
    }

    public record Summary(long total, List<SeverityCount> bySeverity, List<RuleCount> byRule,
            List<SupplierCount> bySupplier, List<MonthCount> byMonth) {
    }

    public record SeverityCount(Severity severity, long total) {
    }

    public record RuleCount(RuleCode ruleCode, long total) {
    }

    /** Os três primeiros campos são nulos nas divergências sem fornecedor, como um DANFE sem XML. */
    public record SupplierCount(UUID supplierId, String taxId, String legalName, long total) {
    }

    /** @param month no formato {@code 2026-12}, pelo dia de São Paulo em que a divergência foi aberta */
    public record MonthCount(String month, long total) {
    }

    /** Uma divergência com o que a torna legível fora do sistema. */
    private record Line(FindingReport.Entry finding, UUID supplierId, String invoice, String order, String payment) {
    }

    private final FindingReport findings;
    private final RecordsLookup records;
    private final SupplierService suppliers;
    private final CompanyService companies;
    private final AuditLog audit;

    ReportService(FindingReport findings, RecordsLookup records, SupplierService suppliers,
            CompanyService companies, AuditLog audit) {
        this.findings = findings;
        this.records = records;
        this.suppliers = suppliers;
        this.companies = companies;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Summary summary(Filter filter) {
        List<Line> lines = lines(filter);
        Map<Severity, Long> bySeverity = count(lines, l -> l.finding().severity());
        Map<RuleCode, Long> byRule = count(lines, l -> l.finding().ruleCode());
        Map<YearMonth, Long> byMonth = new TreeMap<>(count(lines,
                l -> YearMonth.from(LocalDateTime.ofInstant(l.finding().createdAt(), BRAZIL))));
        return new Summary(lines.size(),
                Arrays.stream(Severity.values())
                        .map(s -> new SeverityCount(s, bySeverity.getOrDefault(s, 0L)))
                        .toList(),
                byRule.entrySet().stream()
                        .map(e -> new RuleCount(e.getKey(), e.getValue()))
                        .sorted(Comparator.comparingLong(RuleCount::total).reversed()
                                .thenComparing(RuleCount::ruleCode))
                        .toList(),
                bySupplier(lines),
                byMonth.entrySet().stream()
                        .map(e -> new MonthCount(e.getKey().toString(), e.getValue()))
                        .toList());
    }

    /** O CSV das divergências; a exportação fica na auditoria (RF-052). */
    @Transactional
    public byte[] export(Filter filter) {
        List<Line> lines = lines(filter).stream()
                .sorted(Comparator.comparing((Line l) -> l.finding().severity())
                        .thenComparing(l -> l.finding().createdAt())
                        .thenComparing(l -> l.finding().id()))
                .toList();
        Map<UUID, SupplierView> named = suppliersOf(lines);
        Map<UUID, String> companyTaxIds = companies.all().stream()
                .collect(Collectors.toMap(CompanyView::id, CompanyView::taxIdFormatted));
        byte[] csv = SpreadsheetCsv.write(HEADER, lines.stream().map(l -> row(l, named, companyTaxIds)).toList());
        audit.record("REPORT_EXPORTED", "report", null, Map.of("rows", Integer.toString(lines.size())));
        return csv;
    }

    private static List<String> row(Line line, Map<UUID, SupplierView> named, Map<UUID, String> companyTaxIds) {
        FindingReport.Entry f = line.finding();
        SupplierView supplier = line.supplierId() == null ? null : named.get(line.supplierId());
        return Arrays.asList(f.severity().name(), f.ruleCode().name(), f.status().name(),
                f.companyId() == null ? null : companyTaxIds.get(f.companyId()),
                supplier == null ? null : supplier.taxIdFormatted(),
                supplier == null ? null : supplier.legalName(),
                line.invoice(), line.order(), line.payment(), f.expectedValue(), f.actualValue(),
                new TreeMap<>(f.details()).entrySet().stream()
                        .map(d -> d.getKey() + "=" + d.getValue())
                        .collect(Collectors.joining(", ")),
                DATE_TIME.format(LocalDateTime.ofInstant(f.createdAt(), BRAZIL)),
                DATE_TIME.format(LocalDateTime.ofInstant(f.updatedAt(), BRAZIL)),
                f.id().toString());
    }

    private List<Line> lines(Filter filter) {
        Set<FindingStatus> statuses = filter.statuses() == null || filter.statuses().isEmpty()
                ? PENDING : filter.statuses();
        List<FindingReport.Entry> found = findings.find(new FindingReport.Filter(statuses, filter.severity(),
                filter.ruleCode(), filter.companyId(), filter.period().start(), filter.period().end()));
        References references = records.references(
                found.stream().map(FindingReport.Entry::invoiceId).toList(),
                found.stream().map(FindingReport.Entry::purchaseOrderId).toList(),
                found.stream().map(FindingReport.Entry::paymentId).toList());
        return found.stream()
                .map(f -> line(f, references))
                .filter(l -> filter.supplierId() == null || filter.supplierId().equals(l.supplierId()))
                .toList();
    }

    /** O fornecedor é o da nota; sem nota, o do pedido; sem os dois, o do pagamento. */
    private static Line line(FindingReport.Entry finding, References references) {
        Reference invoice = finding.invoiceId() == null ? null : references.invoices().get(finding.invoiceId());
        Reference order = finding.purchaseOrderId() == null
                ? null : references.orders().get(finding.purchaseOrderId());
        Reference payment = finding.paymentId() == null ? null : references.payments().get(finding.paymentId());
        Reference first = invoice != null ? invoice : order != null ? order : payment;
        return new Line(finding, first == null ? null : first.supplierId(), label(invoice), label(order),
                label(payment));
    }

    private static String label(Reference reference) {
        return reference == null ? null : reference.label();
    }

    private List<SupplierCount> bySupplier(List<Line> lines) {
        Map<UUID, SupplierView> named = suppliersOf(lines);
        Map<UUID, Long> totals = new HashMap<>();
        lines.forEach(l -> totals.merge(l.supplierId(), 1L, Long::sum));
        return totals.entrySet().stream()
                .map(e -> {
                    SupplierView s = e.getKey() == null ? null : named.get(e.getKey());
                    return new SupplierCount(e.getKey(), s == null ? null : s.taxId(),
                            s == null ? null : s.legalName(), e.getValue());
                })
                .sorted(Comparator.comparingLong(SupplierCount::total).reversed()
                        .thenComparing(SupplierCount::legalName, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private Map<UUID, SupplierView> suppliersOf(List<Line> lines) {
        List<UUID> ids = lines.stream().map(Line::supplierId).filter(Objects::nonNull).distinct().toList();
        Map<UUID, SupplierView> found = new HashMap<>();
        for (int from = 0; from < ids.size(); from += BATCH) {
            found.putAll(suppliers.byId(ids.subList(from, Math.min(from + BATCH, ids.size()))));
        }
        return found;
    }

    private static <K> Map<K, Long> count(List<Line> lines, Function<Line, K> key) {
        return lines.stream().collect(Collectors.groupingBy(key, Collectors.counting()));
    }
}
