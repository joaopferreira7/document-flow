package com.documentflow.records.application;

import com.documentflow.records.domain.Invoice;
import com.documentflow.records.domain.InvoiceStatus;
import com.documentflow.records.persistence.InvoiceCancellationRepository;
import com.documentflow.records.persistence.InvoiceInstallmentRepository;
import com.documentflow.records.persistence.InvoiceItemRepository;
import com.documentflow.records.persistence.InvoiceRepository;
import com.documentflow.records.persistence.InvoiceSourceRepository;
import com.documentflow.registry.SupplierService;
import com.documentflow.registry.SupplierView;
import com.documentflow.shared.error.ApiException;
import com.documentflow.shared.taxid.AccessKey;
import com.documentflow.shared.web.PageResponse;
import com.documentflow.shared.web.Period;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.time.Instant;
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

/** Consulta das notas da organização do token. */
@Service
public class InvoiceQueries {

    private final InvoiceRepository invoices;
    private final InvoiceItemRepository items;
    private final InvoiceInstallmentRepository installments;
    private final InvoiceSourceRepository sources;
    private final InvoiceCancellationRepository cancellations;
    private final SupplierService suppliers;

    InvoiceQueries(InvoiceRepository invoices, InvoiceItemRepository items, InvoiceInstallmentRepository installments,
            InvoiceSourceRepository sources, InvoiceCancellationRepository cancellations, SupplierService suppliers) {
        this.invoices = invoices;
        this.items = items;
        this.installments = installments;
        this.sources = sources;
        this.cancellations = cancellations;
        this.suppliers = suppliers;
    }

    /** @param period dias de emissão da nota */
    public record Filter(InvoiceStatus status, UUID companyId, UUID supplierId, Integer number, AccessKey accessKey,
            Period period) {
    }

    /**
     * Um arquivo que trouxe esta nota.
     *
     * @param origin         é dele que vêm os dados da nota
     * @param contentDiffers o conteúdo deste arquivo não é o mesmo do arquivo de origem
     */
    public record InvoiceSourceView(UUID documentId, boolean origin, boolean contentDiffers, BigDecimal totalAmount,
            Instant receivedAt) {
    }

    @Transactional(readOnly = true)
    public PageResponse<InvoiceView> list(Filter filter, Pageable pageable) {
        // ordem fixa; o desempate por id mantém a paginação estável
        Page<Invoice> page = invoices.findAll(matching(filter), PageRequest.of(pageable.getPageNumber(),
                pageable.getPageSize(), Sort.by(Sort.Order.desc("issuedAt"), Sort.Order.desc("id"))));
        Map<UUID, SupplierView> bySupplier = suppliers.byId(
                page.stream().map(Invoice::getSupplierId).collect(Collectors.toSet()));
        return PageResponse.of(page, i -> InvoiceView.of(i, bySupplier.get(i.getSupplierId())));
    }

    @Transactional(readOnly = true)
    public InvoiceDetails get(UUID id) {
        Invoice invoice = find(id);
        return InvoiceDetails.of(invoice, suppliers.get(invoice.getSupplierId()),
                cancellations.findByAccessKey(invoice.getAccessKey().value()).orElse(null),
                items.findByInvoiceIdOrderByLineNumber(id), installments.findByInvoiceIdOrderBySeq(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<InvoiceSourceView> sources(UUID id, Pageable pageable) {
        Invoice invoice = find(id);
        return PageResponse.of(sources.findByInvoiceIdOrderByCreatedAtAscIdAsc(id,
                        PageRequest.of(pageable.getPageNumber(), pageable.getPageSize())),
                s -> new InvoiceSourceView(s.getDocumentId(), s.getDocumentId().equals(invoice.getSourceDocumentId()),
                        s.isContentDiffers(), s.getTotalAmount(), s.getCreatedAt()));
    }

    private Invoice find(UUID id) {
        return invoices.findById(id).orElseThrow(() -> ApiException.notFound("Nota não encontrada."));
    }

    private static Specification<Invoice> matching(Filter f) {
        return (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            if (f.status() != null) {
                where.add(cb.equal(root.get("status"), f.status()));
            }
            if (f.companyId() != null) {
                where.add(cb.equal(root.get("companyId"), f.companyId()));
            }
            if (f.supplierId() != null) {
                where.add(cb.equal(root.get("supplierId"), f.supplierId()));
            }
            if (f.number() != null) {
                where.add(cb.equal(root.get("number"), f.number()));
            }
            if (f.accessKey() != null) {
                where.add(cb.equal(root.get("accessKey"), f.accessKey().value()));
            }
            if (f.period().start() != null) {
                where.add(cb.greaterThanOrEqualTo(root.get("issuedAt"), f.period().start()));
            }
            if (f.period().end() != null) {
                where.add(cb.lessThan(root.get("issuedAt"), f.period().end()));
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
    }
}
