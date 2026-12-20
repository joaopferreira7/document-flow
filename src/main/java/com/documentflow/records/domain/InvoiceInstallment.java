package com.documentflow.records.domain;

import com.documentflow.records.InvoiceContent;
import com.documentflow.shared.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Duplicata da nota, identificada pela posição no XML: o número é opcional e pode se repetir. */
@Entity
@Table(name = "invoice_installment")
public class InvoiceInstallment extends TenantEntity {

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Column(nullable = false, updatable = false)
    private int seq;

    @Column(length = 60)
    private String number;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    protected InvoiceInstallment() {
    }

    public InvoiceInstallment(UUID organizationId, UUID invoiceId, int seq, InvoiceContent.Installment content) {
        super(organizationId);
        this.invoiceId = invoiceId;
        this.seq = seq;
        update(content);
    }

    public void update(InvoiceContent.Installment content) {
        this.number = content.number();
        this.dueDate = content.dueDate();
        this.amount = content.amount();
    }

    public InvoiceContent.Installment content() {
        return new InvoiceContent.Installment(number, dueDate, amount);
    }

    public UUID getInvoiceId() {
        return invoiceId;
    }

    public int getSeq() {
        return seq;
    }
}
