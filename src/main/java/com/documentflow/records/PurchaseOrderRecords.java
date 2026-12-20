package com.documentflow.records;

import com.documentflow.audit.AuditLog;
import com.documentflow.records.domain.PurchaseOrder;
import com.documentflow.records.domain.PurchaseOrderItem;
import com.documentflow.records.persistence.PurchaseOrderItemRepository;
import com.documentflow.records.persistence.PurchaseOrderRepository;
import com.documentflow.shared.tenant.TenantContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Grava os pedidos de um CSV. O pedido é identificado pela empresa e pelo número: reimportar atualiza
 * o que existe, sem trocar os ids, e o arquivo enviado por último vale sobre os anteriores, seja qual
 * for a ordem em que são processados.
 */
@Service
public class PurchaseOrderRecords {

    /** Um pedido lido, com a empresa e o fornecedor já resolvidos. */
    public record Incoming(UUID companyId, UUID supplierId, PurchaseOrderContent content) {
    }

    private record Key(UUID companyId, String orderNumber) {
    }

    private final PurchaseOrderRepository orders;
    private final PurchaseOrderItemRepository items;
    private final CsvImportLock lock;
    private final AuditLog audit;

    PurchaseOrderRecords(PurchaseOrderRepository orders, PurchaseOrderItemRepository items, CsvImportLock lock,
            AuditLog audit) {
        this.orders = orders;
        this.items = items;
        this.lock = lock;
        this.audit = audit;
    }

    /**
     * @param uploadedAt quando o arquivo foi enviado
     * @param uploadedBy quem o enviou; é o autor da substituição na auditoria
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID documentId, Instant uploadedAt, UUID uploadedBy, List<Incoming> incoming) {
        UUID organizationId = TenantContext.current();
        lock.acquire(organizationId);

        // em duas consultas, e não uma por pedido: o arquivo pode ter milhares
        Map<Key, PurchaseOrder> existing = orders.findByCompanyIdInAndOrderNumberIn(
                        incoming.stream().map(Incoming::companyId).collect(Collectors.toSet()),
                        incoming.stream().map(i -> i.content().orderNumber()).collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(o -> new Key(o.getCompanyId(), o.getOrderNumber()), Function.identity()));
        Map<UUID, List<PurchaseOrderItem>> existingItems = items
                .findByPurchaseOrderIdInOrderByLineNumber(existing.values().stream().map(PurchaseOrder::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(PurchaseOrderItem::getPurchaseOrderId));

        List<PurchaseOrderItem> removed = new ArrayList<>();
        List<PurchaseOrderItem> added = new ArrayList<>();
        List<UUID> replaced = new ArrayList<>();
        for (Incoming next : incoming) {
            PurchaseOrder order = existing.get(new Key(next.companyId(), next.content().orderNumber()));
            if (order == null) {
                order = new PurchaseOrder(organizationId, next.companyId(), next.content().orderNumber());
                order.update(next.supplierId(), documentId, uploadedAt, next.content());
                orders.save(order);
                UUID orderId = order.getId();
                next.content().items().forEach(i -> added.add(new PurchaseOrderItem(organizationId, orderId, i)));
            } else if (order.getSourceDocumentId().equals(documentId)
                    || !uploadedAt.isBefore(order.getSourceUploadedAt())) {
                List<PurchaseOrderItem> rows = existingItems.getOrDefault(order.getId(), List.of());
                if (!order.getSupplierId().equals(next.supplierId())
                        || !contentOf(order, rows).equals(next.content())) {
                    replaced.add(order.getId());
                }
                order.update(next.supplierId(), documentId, uploadedAt, next.content());
                merge(organizationId, order.getId(), rows, next.content(), added, removed);
            }
        }
        if (!removed.isEmpty()) {
            items.deleteAll(removed);
            // antes das inserções: a linha nova pode ter o mesmo número da que saiu
            items.flush();
        }
        items.saveAll(added);
        replaced.forEach(id -> audit.record(organizationId, uploadedBy, "PURCHASE_ORDER_REPLACED", "purchase_order",
                id, Map.of("documentId", documentId.toString())));
    }

    /**
     * Atualiza a linha que já existe em vez de recriá-la. Se o número da linha passou a ser de outro
     * produto, ela é outra linha: os vínculos da antiga não podem passar para o produto novo.
     */
    private void merge(UUID organizationId, UUID orderId, List<PurchaseOrderItem> rows,
            PurchaseOrderContent content, List<PurchaseOrderItem> added, List<PurchaseOrderItem> removed) {
        Map<Integer, PurchaseOrderItem> old = rows.stream()
                .collect(Collectors.toMap(PurchaseOrderItem::getLineNumber, Function.identity()));
        for (PurchaseOrderContent.Item item : content.items()) {
            PurchaseOrderItem row = old.get(item.lineNumber());
            if (row != null && row.getItemCode().equals(item.itemCode())) {
                row.update(item);
                old.remove(item.lineNumber());
            } else {
                added.add(new PurchaseOrderItem(organizationId, orderId, item));
            }
        }
        removed.addAll(old.values());
    }

    private static PurchaseOrderContent contentOf(PurchaseOrder order, List<PurchaseOrderItem> rows) {
        return new PurchaseOrderContent(order.getOrderNumber(), order.getIssueDate(), order.getExpectedDeliveryDate(),
                rows.stream().map(PurchaseOrderItem::content).toList());
    }
}
