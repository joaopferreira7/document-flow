package com.documentflow.reconciliation.application;

import com.documentflow.audit.AuditLog;
import com.documentflow.reconciliation.domain.InvoiceItemLink;
import com.documentflow.reconciliation.domain.InvoiceOrderLink;
import com.documentflow.reconciliation.domain.Link;
import com.documentflow.reconciliation.domain.PaymentLink;
import com.documentflow.reconciliation.domain.ReconciliationRun;
import com.documentflow.reconciliation.matching.MatchMethod;
import com.documentflow.reconciliation.persistence.InvoiceItemLinkRepository;
import com.documentflow.reconciliation.persistence.InvoiceOrderLinkRepository;
import com.documentflow.reconciliation.persistence.PaymentLinkRepository;
import com.documentflow.records.RecordsLookup;
import com.documentflow.records.RecordsLookup.PaymentFacts;
import com.documentflow.shared.error.ApiException;
import com.documentflow.shared.security.CurrentUser;
import com.documentflow.shared.tenant.TenantContext;
import com.documentflow.shared.web.PageResponse;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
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

/**
 * Vínculos feitos e desfeitos por um usuário. A decisão dele vale sobre o automático: o que ele criou
 * não é trocado, e o que ele desfez não volta.
 */
@Service
public class LinkService {

    private final Linker linker;
    private final RecordsLookup records;
    private final InvoiceOrderLinkRepository orderLinks;
    private final InvoiceItemLinkRepository itemLinks;
    private final PaymentLinkRepository paymentLinks;
    private final AuditLog audit;
    private final ConferenceRequests requests;

    LinkService(Linker linker, RecordsLookup records, InvoiceOrderLinkRepository orderLinks,
            InvoiceItemLinkRepository itemLinks, PaymentLinkRepository paymentLinks, AuditLog audit,
            ConferenceRequests requests) {
        this.requests = requests;
        this.linker = linker;
        this.records = records;
        this.orderLinks = orderLinks;
        this.itemLinks = itemLinks;
        this.paymentLinks = paymentLinks;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public PageResponse<InvoiceOrderLinkView> orderLinks(UUID invoiceId, UUID purchaseOrderId, Pageable pageable) {
        Map<String, UUID> filter = new LinkedHashMap<>();
        filter.put("invoiceId", invoiceId);
        filter.put("purchaseOrderId", purchaseOrderId);
        return PageResponse.of(orderLinks.findAll(active(filter), sorted(pageable)), InvoiceOrderLinkView::of);
    }

    @Transactional(readOnly = true)
    public PageResponse<InvoiceItemLinkView> itemLinks(UUID invoiceId, UUID purchaseOrderId, Pageable pageable) {
        Map<String, UUID> filter = new LinkedHashMap<>();
        filter.put("invoiceId", invoiceId);
        filter.put("purchaseOrderId", purchaseOrderId);
        return PageResponse.of(itemLinks.findAll(active(filter), sorted(pageable)), InvoiceItemLinkView::of);
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentLinkView> paymentLinks(UUID paymentId, UUID invoiceId, Pageable pageable) {
        Map<String, UUID> filter = new LinkedHashMap<>();
        filter.put("paymentId", paymentId);
        filter.put("invoiceId", invoiceId);
        return PageResponse.of(paymentLinks.findAll(active(filter), sorted(pageable)), PaymentLinkView::of);
    }

    @Transactional
    public InvoiceOrderLinkView linkOrder(UUID invoiceId, UUID purchaseOrderId) {
        linker.lock();
        requireInvoice(invoiceId);
        if (records.orders(List.of(purchaseOrderId)).isEmpty()) {
            throw ApiException.notFound("Pedido não encontrado.");
        }
        InvoiceOrderLink link = confirmOrder(invoiceId, purchaseOrderId);
        audit("LINK_CREATED", "invoice_order_link", link.getId(), invoiceId);
        // o pedido novo pode ter itens para os itens da nota
        linker.relinkInvoices(List.of(invoiceId));
        return InvoiceOrderLinkView.of(link);
    }

    @Transactional
    public void unlinkOrder(UUID linkId) {
        linker.lock();
        InvoiceOrderLink link = orderLinks.findById(linkId).filter(l -> !l.isRejected())
                .orElseThrow(LinkService::linkNotFound);
        link.reject(CurrentUser.get().userId());
        itemLinks.deleteAll(itemLinks.findByInvoiceIdIn(List.of(link.getInvoiceId())).stream()
                .filter(i -> !i.isRejected() && i.getPurchaseOrderId().equals(link.getPurchaseOrderId()))
                .toList());
        itemLinks.flush();
        audit("LINK_REMOVED", "invoice_order_link", link.getId(), link.getInvoiceId());
        linker.relinkInvoices(List.of(link.getInvoiceId()));
    }

    /** O item da nota passa a atender só este item de pedido. */
    @Transactional
    public InvoiceItemLinkView linkItem(UUID invoiceItemId, UUID purchaseOrderItemId) {
        linker.lock();
        UUID invoiceId = records.invoiceIdOfItem(invoiceItemId)
                .orElseThrow(() -> ApiException.notFound("Item da nota não encontrado."));
        UUID orderId = records.orderIdOfItem(purchaseOrderItemId)
                .orElseThrow(() -> ApiException.notFound("Item do pedido não encontrado."));

        InvoiceItemLink link = null;
        List<InvoiceItemLink> replaced = new ArrayList<>();
        for (InvoiceItemLink current : itemLinks.findByInvoiceIdIn(List.of(invoiceId))) {
            if (!current.getInvoiceItemId().equals(invoiceItemId)) {
                continue;
            }
            if (current.getPurchaseOrderItemId().equals(purchaseOrderItemId)) {
                link = current;
            } else if (!current.isRejected()) {
                replaced.add(current);
            }
        }
        // só há um vínculo ativo por item de nota: o antigo sai antes de o novo entrar
        itemLinks.deleteAll(replaced);
        itemLinks.flush();
        if (link == null) {
            link = new InvoiceItemLink(TenantContext.current(), invoiceId, invoiceItemId, orderId,
                    purchaseOrderItemId, MatchMethod.MANUAL);
        }
        link.confirm(CurrentUser.get().userId());
        link = itemLinks.save(link);
        confirmOrder(invoiceId, orderId);
        audit("LINK_CREATED", "invoice_item_link", link.getId(), invoiceId);
        linker.relinkInvoices(List.of(invoiceId));
        return InvoiceItemLinkView.of(link);
    }

    @Transactional
    public void unlinkItem(UUID linkId) {
        linker.lock();
        InvoiceItemLink link = itemLinks.findById(linkId).filter(l -> !l.isRejected())
                .orElseThrow(LinkService::linkNotFound);
        link.reject(CurrentUser.get().userId());
        itemLinks.flush();
        audit("LINK_REMOVED", "invoice_item_link", link.getId(), link.getInvoiceId());
        linker.relinkInvoices(List.of(link.getInvoiceId()));
    }

    /**
     * @param amount quanto do pagamento quita esta nota; nulo é o que ainda não foi alocado a outras
     */
    @Transactional
    public PaymentLinkView linkPayment(UUID paymentId, UUID invoiceId, BigDecimal amount) {
        linker.lock();
        PaymentFacts payment = records.payments(List.of(paymentId)).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Pagamento não encontrado."));
        requireInvoice(invoiceId);

        PaymentLink link = null;
        BigDecimal remaining = payment.amount();
        List<PaymentLink> automatic = new ArrayList<>();
        for (PaymentLink current : paymentLinks.findByPaymentIdIn(List.of(paymentId))) {
            if (current.getInvoiceId().equals(invoiceId)) {
                link = current;
            } else if (current.isAutomatic()) {
                // o palpite do sistema sai: quem decide este pagamento agora é o usuário
                automatic.add(current);
            } else if (current.isManual()) {
                remaining = remaining.subtract(current.getAllocatedAmount());
            }
        }
        BigDecimal allocated = amount != null ? amount.setScale(2) : remaining;
        if (remaining.signum() <= 0) {
            throw ApiException.conflict("O valor do pagamento já está todo alocado a outras notas.");
        }
        if (allocated.compareTo(remaining) > 0) {
            throw ApiException.conflict("O valor alocado passa do que resta do pagamento.");
        }
        paymentLinks.deleteAll(automatic);
        paymentLinks.flush();
        if (link == null) {
            link = new PaymentLink(TenantContext.current(), paymentId, invoiceId, allocated, MatchMethod.MANUAL);
        }
        link.allocate(allocated);
        link.confirm(CurrentUser.get().userId());
        link = paymentLinks.save(link);
        audit("LINK_CREATED", "payment_link", link.getId(), invoiceId);
        return PaymentLinkView.of(link);
    }

    @Transactional
    public void unlinkPayment(UUID linkId) {
        linker.lock();
        PaymentLink link = paymentLinks.findById(linkId).filter(l -> !l.isRejected())
                .orElseThrow(LinkService::linkNotFound);
        link.reject(CurrentUser.get().userId());
        paymentLinks.flush();
        audit("LINK_REMOVED", "payment_link", link.getId(), link.getInvoiceId());
        linker.relinkPayments(List.of(link.getPaymentId()));
    }

    private void requireInvoice(UUID invoiceId) {
        if (records.invoices(List.of(invoiceId)).isEmpty()) {
            throw ApiException.notFound("Nota não encontrada.");
        }
    }

    private InvoiceOrderLink confirmOrder(UUID invoiceId, UUID purchaseOrderId) {
        InvoiceOrderLink link = orderLinks.findByInvoiceIdIn(List.of(invoiceId)).stream()
                .filter(l -> l.getPurchaseOrderId().equals(purchaseOrderId))
                .findFirst()
                .orElseGet(() -> new InvoiceOrderLink(TenantContext.current(), invoiceId, purchaseOrderId,
                        MatchMethod.MANUAL));
        link.confirm(CurrentUser.get().userId());
        return orderLinks.save(link);
    }

    /** Toda decisão do usuário sobre um vínculo é auditada e pede outra conferência. */
    private void audit(String action, String entityType, UUID linkId, UUID invoiceId) {
        audit.record(action, entityType, linkId, Map.of("invoiceId", invoiceId.toString()));
        requests.request(ReconciliationRun.Trigger.CHANGE);
    }

    private static ApiException linkNotFound() {
        return ApiException.notFound("Vínculo não encontrado.");
    }

    private static PageRequest sorted(Pageable pageable) {
        // ordem fixa; o desempate por id mantém a paginação estável
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    }

    /** Os vínculos ativos que têm os ids informados. */
    private static <T extends Link> Specification<T> active(Map<String, UUID> ids) {
        return (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            where.add(cb.isFalse(root.get("rejected")));
            ids.forEach((field, id) -> {
                if (id != null) {
                    where.add(cb.equal(root.get(field), id));
                }
            });
            return cb.and(where.toArray(Predicate[]::new));
        };
    }
}
