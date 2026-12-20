package com.documentflow.records.persistence;

import org.springframework.data.jpa.repository.QueryHints;
import org.hibernate.jpa.HibernateHints;
import jakarta.persistence.QueryHint;
import com.documentflow.records.domain.InvoiceItem;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface InvoiceItemRepository extends JpaRepository<InvoiceItem, UUID> {

    List<InvoiceItem> findByInvoiceIdOrderByLineNumber(UUID invoiceId);

    List<InvoiceItem> findByInvoiceIdInOrderByLineNumber(Collection<UUID> invoiceIds);

    List<InvoiceItem> findByOrderReferenceIn(Collection<String> orderReferences);

    /** As notas de um fornecedor com um item de um dado código. JPQL: o filtro da organização vale. */
    @Query("""
            select distinct i.invoiceId from InvoiceItem i, Invoice n
            where i.invoiceId = n.id and n.supplierId = :supplierId and i.supplierCode = :supplierCode
            """)
    Set<UUID> findInvoiceIdsBySupplierAndCode(UUID supplierId, String supplierCode);

    /** Tudo da organização atual, só para leitura: o Hibernate não acompanha mudanças nelas. */
    @QueryHints(@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true"))
    List<InvoiceItem> findAllBy();
}
