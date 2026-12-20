package com.documentflow.records.persistence;

import org.springframework.data.jpa.repository.QueryHints;
import org.hibernate.jpa.HibernateHints;
import jakarta.persistence.QueryHint;
import com.documentflow.records.domain.InvoiceInstallment;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InvoiceInstallmentRepository extends JpaRepository<InvoiceInstallment, UUID> {

    List<InvoiceInstallment> findByInvoiceIdOrderBySeq(UUID invoiceId);

    /** Tudo da organização atual, só para leitura: o Hibernate não acompanha mudanças nelas. */
    @QueryHints(@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true"))
    List<InvoiceInstallment> findAllBy();
}
