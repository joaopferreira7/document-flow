package com.documentflow.reconciliation.application;

import com.documentflow.document.DanfeLookup;
import com.documentflow.processing.JobQueue;
import com.documentflow.processing.JobType;
import com.documentflow.reconciliation.domain.Finding;
import com.documentflow.reconciliation.domain.FindingAction;
import com.documentflow.reconciliation.domain.FindingEvent;
import com.documentflow.reconciliation.domain.ReconciliationRun;
import com.documentflow.reconciliation.persistence.FindingEventRepository;
import com.documentflow.reconciliation.persistence.FindingRepository;
import com.documentflow.reconciliation.persistence.InvoiceItemLinkRepository;
import com.documentflow.reconciliation.persistence.InvoiceOrderLinkRepository;
import com.documentflow.reconciliation.persistence.PaymentLinkRepository;
import com.documentflow.reconciliation.persistence.ReconciliationRunRepository;
import com.documentflow.reconciliation.rules.FindingCandidate;
import com.documentflow.reconciliation.rules.ReconciliationContext;
import com.documentflow.reconciliation.rules.RuleCode;
import com.documentflow.reconciliation.rules.RuleSettings;
import com.documentflow.reconciliation.rules.Rules;
import com.documentflow.reconciliation.rules.ValidationRule;
import com.documentflow.records.RecordsLookup;
import com.documentflow.records.RecordsSnapshot;
import com.documentflow.registry.CompanyService;
import com.documentflow.registry.CompanyView;
import com.documentflow.registry.SupplierService;
import com.documentflow.registry.SupplierView;
import com.documentflow.shared.tenant.TenantContext;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Executa a conferência que está esperando: aplica as regras a todos os registros da organização e
 * acerta as divergências. Como ela olha tudo, o que não foi achado agora deixou de ocorrer.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class ConferenceRunner {

    private static final Logger log = LoggerFactory.getLogger(ConferenceRunner.class);
    /** "Vencido" se decide pelo dia de quem usa o sistema, e não pelo de Greenwich. */
    private static final ZoneId BRAZIL = ZoneId.of("America/Sao_Paulo");
    private static final int BATCH = 1000;

    private final Linker linker;
    private final ReconciliationRunRepository runs;
    private final FindingRepository findings;
    private final FindingEventRepository events;
    private final InvoiceOrderLinkRepository orderLinks;
    private final InvoiceItemLinkRepository itemLinks;
    private final PaymentLinkRepository paymentLinks;
    private final RuleSettingService ruleSettings;
    private final RecordsLookup records;
    private final DanfeLookup danfes;
    private final SupplierService suppliers;
    private final CompanyService companies;
    private final JobQueue queue;
    private final Clock clock;
    private final List<ValidationRule> rules = Rules.all();

    ConferenceRunner(Linker linker, ReconciliationRunRepository runs, FindingRepository findings,
            FindingEventRepository events, InvoiceOrderLinkRepository orderLinks,
            InvoiceItemLinkRepository itemLinks, PaymentLinkRepository paymentLinks,
            RuleSettingService ruleSettings, RecordsLookup records, DanfeLookup danfes, SupplierService suppliers,
            CompanyService companies, JobQueue queue, Clock clock) {
        this.queue = queue;
        this.linker = linker;
        this.runs = runs;
        this.findings = findings;
        this.events = events;
        this.orderLinks = orderLinks;
        this.itemLinks = itemLinks;
        this.paymentLinks = paymentLinks;
        this.ruleSettings = ruleSettings;
        this.records = records;
        this.danfes = danfes;
        this.suppliers = suppliers;
        this.companies = companies;
        this.clock = clock;
    }

    void runPending() {
        linker.lock();
        runs.findByStatus(ReconciliationRun.Status.PENDING).ifPresent(this::run);
    }

    /** Um job desistiu: se não sobrou outro, a conferência que esperava não vai acontecer. */
    void failPending() {
        linker.lock();
        if (queue.hasUnfinishedWithoutDocument(TenantContext.current(), JobType.RECONCILIATION)) {
            return;
        }
        runs.findByStatus(ReconciliationRun.Status.PENDING).ifPresent(run -> run.failed(clock.instant()));
    }

    /**
     * Registro importado e ainda não vinculado faria a conferência inventar divergências. Quem vincula pede
     * outra conferência quando termina, então esta pode só esperar.
     */
    private boolean stillLinking() {
        return queue.awaitingFirstAttempt(TenantContext.current(), JobType.RECONCILIATION);
    }

    private void run(ReconciliationRun run) {
        if (stillLinking()) {
            return;
        }
        Map<RuleCode, RuleSettings> settings = ruleSettings.effective();
        ReconciliationContext context = context();
        // uma importação pode ter sido gravada durante a leitura; a vinculação dela espera a nossa trava
        if (stillLinking()) {
            return;
        }
        Map<String, FindingCandidate> found = new LinkedHashMap<>();
        for (ValidationRule rule : rules) {
            RuleSettings ofRule = settings.get(rule.code());
            if (ofRule.enabled()) {
                rule.evaluate(context, ofRule).forEach(c -> found.put(c.fingerprint(), c));
            }
        }
        apply(run, settings, found);
    }

    private ReconciliationContext context() {
        RecordsSnapshot snapshot = records.snapshot();
        Map<UUID, String> supplierTaxIds = supplierTaxIds(snapshot);
        Map<UUID, String> companyTaxIds = companies.all().stream()
                .collect(Collectors.toMap(CompanyView::id, CompanyView::taxId));
        return new ReconciliationContext(LocalDate.ofInstant(clock.instant(), BRAZIL), snapshot,
                orderLinks.findByRejectedFalse().stream()
                        .map(l -> new ReconciliationContext.OrderLink(l.getInvoiceId(), l.getPurchaseOrderId(),
                                l.isManual()))
                        .toList(),
                itemLinks.findByRejectedFalse().stream()
                        .map(l -> new ReconciliationContext.ItemLink(l.getInvoiceItemId(),
                                l.getPurchaseOrderItemId()))
                        .toList(),
                paymentLinks.findByRejectedFalse().stream()
                        .map(l -> new ReconciliationContext.PaymentLink(l.getPaymentId(), l.getInvoiceId(),
                                l.getAllocatedAmount()))
                        .toList(),
                supplierTaxIds, companyTaxIds,
                danfes.all().stream()
                        .map(d -> new ReconciliationContext.Danfe(d.documentId(), d.accessKey(),
                                LocalDate.ofInstant(d.uploadedAt(), BRAZIL)))
                        .toList());
    }

    /** Em lotes: o PostgreSQL limita quantos parâmetros cabem numa consulta. */
    private Map<UUID, String> supplierTaxIds(RecordsSnapshot snapshot) {
        List<UUID> ids = Stream.concat(
                        snapshot.invoices().stream().map(RecordsSnapshot.Invoice::supplierId),
                        snapshot.orders().stream().map(RecordsSnapshot.Order::supplierId))
                .distinct()
                .toList();
        Map<UUID, String> taxIds = new HashMap<>();
        for (int from = 0; from < ids.size(); from += BATCH) {
            suppliers.byId(Set.copyOf(ids.subList(from, Math.min(from + BATCH, ids.size()))))
                    .values()
                    .forEach(s -> taxIds.put(s.id(), s.taxId()));
        }
        return taxIds;
    }

    private void apply(ReconciliationRun run, Map<RuleCode, RuleSettings> settings,
            Map<String, FindingCandidate> found) {
        Instant now = clock.instant();
        UUID organizationId = TenantContext.current();
        List<FindingEvent> history = new ArrayList<>();
        List<Finding> created = new ArrayList<>();
        int reopened = 0;
        int resolved = 0;
        Map<String, FindingCandidate> missing = new LinkedHashMap<>(found);
        for (Finding finding : findings.findAllBy()) {
            FindingCandidate again = missing.remove(finding.getFingerprint());
            FindingAction action = (again != null ? finding.reproduce(again, run.getId())
                    : finding.disappear(run.getId(), now)).orElse(null);
            if (action != null) {
                history.add(new FindingEvent(organizationId, finding.getId(), action, null, null, now));
                reopened += action == FindingAction.REOPENED ? 1 : 0;
                resolved += action == FindingAction.RESOLVED ? 1 : 0;
            }
        }
        for (FindingCandidate candidate : missing.values()) {
            Finding finding = new Finding(organizationId, candidate, run.getId());
            created.add(finding);
            history.add(new FindingEvent(organizationId, finding.getId(), FindingAction.OPENED, null, null, now));
        }
        findings.saveAll(created);
        // o histórico aponta para as divergências novas
        findings.flush();
        events.saveAll(history);
        run.succeeded(snapshotOf(settings), created.size(), reopened, resolved, now);
        log.info("Conferência concluída: {} abertas, {} reabertas, {} resolvidas", created.size(), reopened,
                resolved);
    }

    private static Map<String, String> snapshotOf(Map<RuleCode, RuleSettings> settings) {
        Map<String, String> snapshot = new LinkedHashMap<>();
        settings.forEach((code, s) -> snapshot.put(code.name(), (s.enabled() ? s.severity().name() : "DISABLED")
                + s.parameters().entrySet().stream()
                        .map(p -> " " + p.getKey().key() + "=" + p.getValue().toPlainString())
                        .collect(Collectors.joining())));
        return snapshot;
    }
}
