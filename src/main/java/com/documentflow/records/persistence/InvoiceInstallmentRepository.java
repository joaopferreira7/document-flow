package com.documentflow.records.persistence;

import com.documentflow.records.domain.InvoiceInstallment;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InvoiceInstallmentRepository extends JpaRepository<InvoiceInstallment, UUID> {

    List<InvoiceInstallment> findByInvoiceIdOrderBySeq(UUID invoiceId);
}
