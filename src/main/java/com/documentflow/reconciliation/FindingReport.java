package com.documentflow.reconciliation;

import com.documentflow.reconciliation.domain.Finding;
import com.documentflow.reconciliation.domain.FindingStatus;
import com.documentflow.reconciliation.persistence.FindingRepository;
import com.documentflow.reconciliation.rules.RuleCode;
import com.documentflow.reconciliation.rules.Severity;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** As divergências da organização atual, para os relatórios: todas de uma vez, sem paginação. */
@Service
@Transactional(readOnly = true)
public class FindingReport {

    /** Nulo não filtra; {@code statuses} é obrigatório. {@code createdBefore} fica de fora do período. */
    public record Filter(Set<FindingStatus> statuses, Severity severity, RuleCode ruleCode, UUID companyId,
            Instant createdFrom, Instant createdBefore) {
    }

    public record Entry(UUID id, RuleCode ruleCode, Severity severity, FindingStatus status, UUID companyId,
            UUID invoiceId, UUID purchaseOrderId, UUID paymentId, String expectedValue, String actualValue,
            Map<String, String> details, Instant createdAt, Instant updatedAt) {
    }

    private final FindingRepository findings;

    FindingReport(FindingRepository findings) {
        this.findings = findings;
    }

    public List<Entry> find(Filter filter) {
        return findings.findAll(matching(filter)).stream()
                .map(FindingReport::entry)
                .toList();
    }

    private static Entry entry(Finding f) {
        return new Entry(f.getId(), f.getRuleCode(), f.getSeverity(), f.getStatus(), f.getCompanyId(),
                f.getInvoiceId(), f.getPurchaseOrderId(), f.getPaymentId(), f.getExpectedValue(),
                f.getActualValue(), f.getDetails(), f.getCreatedAt(), f.getUpdatedAt());
    }

    private static Specification<Finding> matching(Filter f) {
        return (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            where.add(root.get("status").in(f.statuses()));
            if (f.severity() != null) {
                where.add(cb.equal(root.get("severity"), f.severity()));
            }
            if (f.ruleCode() != null) {
                where.add(cb.equal(root.get("ruleCode"), f.ruleCode()));
            }
            if (f.companyId() != null) {
                where.add(cb.equal(root.get("companyId"), f.companyId()));
            }
            if (f.createdFrom() != null) {
                where.add(cb.greaterThanOrEqualTo(root.get("createdAt"), f.createdFrom()));
            }
            if (f.createdBefore() != null) {
                where.add(cb.lessThan(root.get("createdAt"), f.createdBefore()));
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
    }
}
