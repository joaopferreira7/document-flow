package com.documentflow.records.application;

import com.documentflow.records.domain.Payment;
import com.documentflow.records.persistence.PaymentRepository;
import com.documentflow.registry.SupplierService;
import com.documentflow.registry.SupplierView;
import com.documentflow.shared.error.ApiException;
import com.documentflow.shared.web.PageResponse;
import com.documentflow.shared.web.Period;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Consulta dos pagamentos da organização do token. */
@Service
public class PaymentQueries {

    /** @param period dias do pagamento */
    public record Filter(UUID companyId, UUID supplierId, String externalReference, Period period) {
    }

    private final PaymentRepository payments;
    private final SupplierService suppliers;

    PaymentQueries(PaymentRepository payments, SupplierService suppliers) {
        this.payments = payments;
        this.suppliers = suppliers;
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentView> list(Filter filter, Pageable pageable) {
        // ordem fixa; o desempate por id mantém a paginação estável
        Page<Payment> page = payments.findAll(matching(filter), PageRequest.of(pageable.getPageNumber(),
                pageable.getPageSize(), Sort.by(Sort.Order.desc("paymentDate"), Sort.Order.desc("id"))));
        Map<UUID, SupplierView> bySupplier = suppliers.byId(
                page.stream().map(Payment::getSupplierId).collect(Collectors.toSet()));
        return PageResponse.of(page, p -> PaymentView.of(p, bySupplier.get(p.getSupplierId())));
    }

    @Transactional(readOnly = true)
    public PaymentView get(UUID id) {
        Payment payment = payments.findById(id)
                .orElseThrow(() -> ApiException.notFound("Pagamento não encontrado."));
        return PaymentView.of(payment, suppliers.get(payment.getSupplierId()));
    }

    private static Specification<Payment> matching(Filter f) {
        return (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            if (f.companyId() != null) {
                where.add(cb.equal(root.get("companyId"), f.companyId()));
            }
            if (f.supplierId() != null) {
                where.add(cb.equal(root.get("supplierId"), f.supplierId()));
            }
            if (f.externalReference() != null) {
                where.add(cb.equal(root.get("externalReference"), f.externalReference()));
            }
            if (f.period().from() != null) {
                where.add(cb.greaterThanOrEqualTo(root.get("paymentDate"), f.period().from()));
            }
            if (f.period().to() != null) {
                where.add(cb.lessThanOrEqualTo(root.get("paymentDate"), f.period().to()));
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
    }
}
