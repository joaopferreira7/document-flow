package com.documentflow.reconciliation.application;

import com.documentflow.audit.AuditLog;
import com.documentflow.reconciliation.domain.Finding;
import com.documentflow.reconciliation.domain.FindingAction;
import com.documentflow.reconciliation.domain.FindingEvent;
import com.documentflow.reconciliation.domain.FindingStatus;
import com.documentflow.reconciliation.persistence.FindingEventRepository;
import com.documentflow.reconciliation.persistence.FindingRepository;
import com.documentflow.reconciliation.rules.RuleCode;
import com.documentflow.reconciliation.rules.Severity;
import com.documentflow.shared.error.ApiException;
import com.documentflow.shared.security.CurrentUser;
import com.documentflow.shared.tenant.TenantContext;
import com.documentflow.shared.web.PageResponse;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Consulta e tratamento das divergências (RF-036). */
@Service
public class FindingService {

    /** Os filtros da listagem; nulo não filtra. */
    public record Filter(FindingStatus status, Severity severity, RuleCode ruleCode, UUID companyId,
            UUID invoiceId, UUID purchaseOrderId, UUID paymentId) {
    }

    private final Linker linker;
    private final FindingRepository findings;
    private final FindingEventRepository events;
    private final AuditLog audit;
    private final Clock clock;

    FindingService(Linker linker, FindingRepository findings, FindingEventRepository events, AuditLog audit,
            Clock clock) {
        this.linker = linker;
        this.findings = findings;
        this.events = events;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<FindingView> list(Filter filter, Pageable pageable) {
        // ordem fixa; o desempate por id mantém a paginação estável
        PageRequest page = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        return PageResponse.of(findings.findAll(matching(filter), page), FindingView::of);
    }

    @Transactional(readOnly = true)
    public FindingHistory get(UUID id) {
        return new FindingHistory(FindingView.of(find(id)), events.findByFindingIdOrderBySeq(id).stream()
                .map(FindingHistory.FindingEventView::of)
                .toList());
    }

    @Transactional
    public FindingView acknowledge(UUID id, long version, String comment) {
        return decide(id, version, comment, FindingAction.ACKNOWLEDGED);
    }

    @Transactional
    public FindingView dismiss(UUID id, long version, String comment) {
        return decide(id, version, comment, FindingAction.DISMISSED);
    }

    private FindingView decide(UUID id, long version, String comment, FindingAction action) {
        // a conferência não pode mexer na divergência enquanto o usuário decide sobre ela
        linker.lock();
        Finding finding = find(id);
        if (finding.getVersion() != version) {
            throw ApiException.conflict("A divergência mudou desde que foi lida. Consulte-a de novo.");
        }
        boolean allowed = action == FindingAction.DISMISSED ? finding.dismiss() : finding.acknowledge();
        if (!allowed) {
            throw ApiException.conflict("A situação atual da divergência não permite esta ação.");
        }
        finding = findings.saveAndFlush(finding);
        events.save(new FindingEvent(TenantContext.current(), id, action, CurrentUser.get().userId(),
                comment == null || comment.isBlank() ? null : comment.strip(), clock.instant()));
        audit.record("FINDING_" + action.name(), "finding", id, Map.of("ruleCode", finding.getRuleCode().name()));
        return FindingView.of(finding);
    }

    private Finding find(UUID id) {
        return findings.findById(id).orElseThrow(() -> ApiException.notFound("Divergência não encontrada."));
    }

    private static Specification<Finding> matching(Filter filter) {
        Map<String, Object> wanted = new LinkedHashMap<>();
        wanted.put("status", filter.status());
        wanted.put("severity", filter.severity());
        wanted.put("ruleCode", filter.ruleCode());
        wanted.put("companyId", filter.companyId());
        wanted.put("invoiceId", filter.invoiceId());
        wanted.put("purchaseOrderId", filter.purchaseOrderId());
        wanted.put("paymentId", filter.paymentId());
        return (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            wanted.forEach((field, value) -> {
                if (value != null) {
                    where.add(cb.equal(root.get(field), value));
                }
            });
            return cb.and(where.toArray(Predicate[]::new));
        };
    }
}
