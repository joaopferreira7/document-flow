package com.documentflow.records;

import com.documentflow.records.domain.Invoice;
import com.documentflow.records.domain.InvoiceCancellation;
import com.documentflow.records.domain.InvoiceInstallment;
import com.documentflow.records.domain.InvoiceItem;
import com.documentflow.records.domain.InvoiceSource;
import com.documentflow.records.persistence.InvoiceCancellationRepository;
import com.documentflow.records.persistence.InvoiceInstallmentRepository;
import com.documentflow.records.persistence.InvoiceItemRepository;
import com.documentflow.records.persistence.InvoiceRepository;
import com.documentflow.records.persistence.InvoiceSourceRepository;
import com.documentflow.shared.taxid.AccessKey;
import com.documentflow.shared.tenant.TenantContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Grava o que a importação leu. Uma nota pode vir em mais de um arquivo e o cancelamento dela em
 * outro, em qualquer ordem e ao mesmo tempo. Por isso tudo que depende de outro documento é decidido
 * sob uma trava por chave de acesso: o resultado final é o mesmo seja qual for a ordem.
 */
@Service
public class InvoiceRecords {

    private final InvoiceRepository invoices;
    private final InvoiceItemRepository items;
    private final InvoiceInstallmentRepository installments;
    private final InvoiceSourceRepository sources;
    private final InvoiceCancellationRepository cancellations;
    private final JdbcClient jdbc;

    InvoiceRecords(InvoiceRepository invoices, InvoiceItemRepository items, InvoiceInstallmentRepository installments,
            InvoiceSourceRepository sources, InvoiceCancellationRepository cancellations, JdbcClient jdbc) {
        this.invoices = invoices;
        this.items = items;
        this.installments = installments;
        this.sources = sources;
        this.cancellations = cancellations;
        this.jdbc = jdbc;
    }

    /**
     * Grava a nota lida de um documento. O primeiro documento de uma chave é a origem dos dados, e só
     * ele os atualiza ao ser reprocessado; os outros ficam registrados com a marca de que o conteúdo
     * confere ou não.
     *
     * @return o documento do cancelamento, se ele já tinha chegado
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<UUID> record(UUID documentId, UUID companyId, UUID supplierId, InvoiceContent content) {
        UUID organizationId = TenantContext.current();
        lock(organizationId, content.accessKey());

        Invoice invoice = invoices.findByAccessKey(content.accessKey().value()).orElse(null);
        boolean differs = false;
        if (invoice == null) {
            invoice = invoices.save(new Invoice(organizationId, documentId, companyId, supplierId, content));
            saveLines(invoice, content);
        } else if (invoice.getSourceDocumentId().equals(documentId)) {
            invoice.update(companyId, supplierId, content);
            saveLines(invoice, content);
        } else {
            InvoiceContent stored = contentOf(invoice);
            // sem o desconto gravado não há como dizer que ele mudou
            boolean unread = stored.items().stream().anyMatch(i -> i.discountAmount() == null);
            differs = !invoice.getCompanyId().equals(companyId) || !invoice.getSupplierId().equals(supplierId)
                    || !stored.equals(unread ? content.withoutDiscounts() : content);
        }

        UUID invoiceId = invoice.getId();
        InvoiceSource source = sources.findByInvoiceIdAndDocumentId(invoiceId, documentId)
                .orElseGet(() -> new InvoiceSource(organizationId, invoiceId, documentId));
        source.update(differs, content.totalAmount());
        sources.save(source);

        Optional<InvoiceCancellation> cancellation = cancellations.findByAccessKey(content.accessKey().value());
        if (cancellation.isPresent()) {
            invoice.cancel();
        }
        return cancellation.map(InvoiceCancellation::getDocumentId);
    }

    /**
     * Registra o cancelamento, com ou sem a nota. Se a chave já foi cancelada por outro documento, vale
     * o primeiro.
     *
     * @return a empresa da nota, se ela já tinha chegado
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<UUID> cancel(UUID documentId, AccessKey accessKey, Instant cancelledAt, String protocol) {
        UUID organizationId = TenantContext.current();
        lock(organizationId, accessKey);

        Optional<InvoiceCancellation> existing = cancellations.findByAccessKey(accessKey.value());
        if (existing.isEmpty()) {
            cancellations.save(new InvoiceCancellation(organizationId, accessKey, documentId, cancelledAt, protocol));
        } else if (existing.get().getDocumentId().equals(documentId)) {
            existing.get().update(cancelledAt, protocol);
        }

        Optional<Invoice> invoice = invoices.findByAccessKey(accessKey.value());
        invoice.ifPresent(Invoice::cancel);
        return invoice.map(Invoice::getCompanyId);
    }

    /**
     * A empresa da nota desta chave, se o XML já chegou. Toma a trava da chave: quem grava o XML e quem
     * grava o DANFE ao mesmo tempo não podem deixar de se ver.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<UUID> companyOf(AccessKey accessKey) {
        lock(TenantContext.current(), accessKey);
        return invoices.findByAccessKey(accessKey.value()).map(Invoice::getCompanyId);
    }

    /** Vale até o fim da transação. Duas chaves com o mesmo hash só esperariam uma pela outra. */
    private void lock(UUID organizationId, AccessKey accessKey) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))")
                .param("key", "invoice:" + organizationId + ":" + accessKey.value())
                .query((rs, row) -> true).single();
    }

    private InvoiceContent contentOf(Invoice invoice) {
        return new InvoiceContent(invoice.getAccessKey(), invoice.getSeries(), invoice.getNumber(),
                invoice.getIssuedAt(), invoice.getProductsAmount(), invoice.getTotalAmount(),
                invoice.getOrderReference(), invoice.getAuthorizationProtocol(),
                items.findByInvoiceIdOrderByLineNumber(invoice.getId()).stream().map(InvoiceItem::content).toList(),
                installments.findByInvoiceIdOrderBySeq(invoice.getId()).stream().map(InvoiceInstallment::content)
                        .toList());
    }

    /** Atualiza a linha que já existe em vez de recriá-la: o id dela não pode mudar. */
    private void saveLines(Invoice invoice, InvoiceContent content) {
        UUID organizationId = invoice.getOrganizationId();
        UUID invoiceId = invoice.getId();

        Map<Integer, InvoiceItem> oldItems = items.findByInvoiceIdOrderByLineNumber(invoiceId).stream()
                .collect(Collectors.toMap(InvoiceItem::getLineNumber, Function.identity()));
        List<InvoiceItem> newItems = new ArrayList<>();
        for (InvoiceContent.Item item : content.items()) {
            InvoiceItem old = oldItems.remove(item.lineNumber());
            if (old == null) {
                newItems.add(new InvoiceItem(organizationId, invoiceId, item));
            } else {
                old.update(item);
            }
        }
        items.saveAll(newItems);
        items.deleteAll(oldItems.values());

        Map<Integer, InvoiceInstallment> oldInstallments = installments.findByInvoiceIdOrderBySeq(invoiceId).stream()
                .collect(Collectors.toMap(InvoiceInstallment::getSeq, Function.identity()));
        List<InvoiceInstallment> newInstallments = new ArrayList<>();
        int seq = 0;
        for (InvoiceContent.Installment installment : content.installments()) {
            InvoiceInstallment old = oldInstallments.remove(++seq);
            if (old == null) {
                newInstallments.add(new InvoiceInstallment(organizationId, invoiceId, seq, installment));
            } else {
                old.update(installment);
            }
        }
        installments.saveAll(newInstallments);
        installments.deleteAll(oldInstallments.values());
    }
}
