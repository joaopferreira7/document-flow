package com.documentflow.records.application;

import com.documentflow.records.domain.PurchaseOrder;
import com.documentflow.records.persistence.PurchaseOrderItemRepository;
import com.documentflow.records.persistence.PurchaseOrderRepository;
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

/** Consulta dos pedidos da organização do token. */
@Service
public class PurchaseOrderQueries {

    /**
     * @param orderNumber já em maiúsculas, como é gravado
     * @param period      dias de emissão do pedido
     */
    public record Filter(UUID companyId, UUID supplierId, String orderNumber, Period period) {
    }

    private final PurchaseOrderRepository orders;
    private final PurchaseOrderItemRepository items;
    private final SupplierService suppliers;

    PurchaseOrderQueries(PurchaseOrderRepository orders, PurchaseOrderItemRepository items,
            SupplierService suppliers) {
        this.orders = orders;
        this.items = items;
        this.suppliers = suppliers;
    }

    @Transactional(readOnly = true)
    public PageResponse<PurchaseOrderView> list(Filter filter, Pageable pageable) {
        // ordem fixa; o desempate por id mantém a paginação estável
        Page<PurchaseOrder> page = orders.findAll(matching(filter), PageRequest.of(pageable.getPageNumber(),
                pageable.getPageSize(), Sort.by(Sort.Order.desc("issueDate"), Sort.Order.desc("id"))));
        Map<UUID, SupplierView> bySupplier = suppliers.byId(
                page.stream().map(PurchaseOrder::getSupplierId).collect(Collectors.toSet()));
        return PageResponse.of(page, o -> PurchaseOrderView.of(o, bySupplier.get(o.getSupplierId())));
    }

    @Transactional(readOnly = true)
    public PurchaseOrderDetails get(UUID id) {
        PurchaseOrder order = orders.findById(id)
                .orElseThrow(() -> ApiException.notFound("Pedido não encontrado."));
        return PurchaseOrderDetails.of(order, suppliers.get(order.getSupplierId()),
                items.findByPurchaseOrderIdInOrderByLineNumber(List.of(id)));
    }

    private static Specification<PurchaseOrder> matching(Filter f) {
        return (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            if (f.companyId() != null) {
                where.add(cb.equal(root.get("companyId"), f.companyId()));
            }
            if (f.supplierId() != null) {
                where.add(cb.equal(root.get("supplierId"), f.supplierId()));
            }
            if (f.orderNumber() != null) {
                where.add(cb.equal(root.get("orderNumber"), f.orderNumber()));
            }
            if (f.period().from() != null) {
                where.add(cb.greaterThanOrEqualTo(root.get("issueDate"), f.period().from()));
            }
            if (f.period().to() != null) {
                where.add(cb.lessThanOrEqualTo(root.get("issueDate"), f.period().to()));
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
    }
}
